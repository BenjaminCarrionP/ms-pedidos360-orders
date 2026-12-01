package cl.duoc.pedidos360.orders.service;

import cl.duoc.pedidos360.orders.client.CatalogClient;
import cl.duoc.pedidos360.orders.client.CatalogClient.ProductInfo;
import cl.duoc.pedidos360.orders.client.CatalogClient.StockItem;
import cl.duoc.pedidos360.orders.dto.CreateOrderRequest;
import cl.duoc.pedidos360.orders.dto.OrdersSummary;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.event.OrderDeletedEvent;
import cl.duoc.pedidos360.orders.event.RequestActor;
import cl.duoc.pedidos360.orders.exception.BusinessRuleException;
import cl.duoc.pedidos360.orders.exception.NotFoundException;
import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderItem;
import cl.duoc.pedidos360.orders.model.OrderStatus;
import cl.duoc.pedidos360.orders.repository.OrderRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private final OrderRepository repository;
    private final CatalogClient catalog;
    private final ApplicationEventPublisher events;

    /**
     * {@code events} es el publicador de eventos de Spring: el servicio solo anuncia "el pedido cambió";
     * la capa de mensajería decide qué enviar a RabbitMQ y lo hace después del commit.
     */
    public OrderService(OrderRepository repository, CatalogClient catalog, ApplicationEventPublisher events) {
        this.repository = repository;
        this.catalog = catalog;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> find(String customerId, OrderStatus status) {
        if (customerId != null && status != null) {
            return repository.findByCustomerIdAndStatusOrderByCreatedAtDesc(customerId, status);
        }
        if (customerId != null) {
            return repository.findByCustomerIdOrderByCreatedAtDesc(customerId);
        }
        if (status != null) {
            return repository.findByStatusOrderByCreatedAtDesc(status);
        }
        return repository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public CustomerOrder findById(Long id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Pedido " + id + " no existe"));
    }

    /** Crea el pedido en estado CREADO copiando nombre y precio vigentes desde el catálogo. */
    @Transactional
    public CustomerOrder create(CreateOrderRequest request) {
        Map<Long, Integer> quantities = request.items().stream()
                .collect(Collectors.toMap(CreateOrderRequest.Item::productId, CreateOrderRequest.Item::quantity,
                        Integer::sum));

        CustomerOrder order = new CustomerOrder();
        order.setCustomerId(request.customerId());
        order.setCustomerName(request.customerName());
        order.setCustomerEmail(request.customerEmail());
        order.setNotes(request.notes());
        order.setLastChangedBy(request.customerName());

        quantities.forEach((productId, quantity) -> {
            ProductInfo product = catalog.getProduct(productId);
            if (!Boolean.TRUE.equals(product.active())) {
                throw new BusinessRuleException("El producto " + product.name() + " no está disponible");
            }
            order.addItem(new OrderItem(product.id(), product.name(), product.price(), quantity));
        });
        CustomerOrder saved = repository.save(order);
        events.publishEvent(OrderChangedEvent.created(saved));
        return saved;
    }

    /**
     * Cambia el estado aplicando las reglas del negocio:
     * - solo se permiten las transiciones definidas en {@link OrderStatus#allowedNext()}
     *   (por ejemplo, no se puede DESPACHAR sin haber ACEPTADO);
     * - al ACEPTAR se descuenta el stock en catalog (si no alcanza, el pedido no cambia);
     * - al CANCELAR un pedido que ya descontó stock, el stock se repone.
     */
    @Transactional
    public CustomerOrder changeStatus(Long id, OrderStatus next, String changedBy) {
        // Bloquea el pedido hasta el commit: dos cambios simultáneos (un doble clic, dos operadores) se
        // ejecutan uno después del otro, y el segundo ya ve el estado que dejó el primero.
        CustomerOrder order = findForUpdate(id);
        OrderStatus current = order.getStatus();
        if (!current.canTransitionTo(next)) {
            String allowed = current.allowedNext().isEmpty() ? "ninguno (estado final)"
                    : current.allowedNext().stream().map(Enum::name).collect(Collectors.joining(", "));
            throw new BusinessRuleException("Transición inválida: " + current + " → " + next
                    + ". Desde " + current + " solo se permite: " + allowed);
        }

        List<StockItem> stockItems = order.getItems().stream()
                .map(i -> new StockItem(i.getProductId(), i.getQuantity())).toList();
        if (next == OrderStatus.ACEPTADO) {
            catalog.decreaseStock(stockItems);
        } else if (next == OrderStatus.CANCELADO && current.stockReserved()) {
            catalog.increaseStock(stockItems);
        }

        order.setStatus(next);
        order.setLastChangedBy(changedBy);
        CustomerOrder saved = repository.save(order);
        events.publishEvent(OrderChangedEvent.statusChanged(saved, current));
        return saved;
    }

    /** Solo se eliminan pedidos que no tienen stock comprometido (CREADO o CANCELADO). */
    @Transactional
    public void delete(Long id) {
        CustomerOrder order = findForUpdate(id);
        if (order.getStatus() != OrderStatus.CREADO && order.getStatus() != OrderStatus.CANCELADO) {
            throw new BusinessRuleException("Solo se pueden eliminar pedidos en estado CREADO o CANCELADO (actual: "
                    + order.getStatus() + ")");
        }
        repository.delete(order);
        events.publishEvent(OrderDeletedEvent.of(order, RequestActor.current()));
    }

    @Transactional(readOnly = true)
    public OrdersSummary summary(String customerId) {
        List<CustomerOrder> orders = find(customerId, null);
        Map<OrderStatus, Long> byStatus = new EnumMap<>(OrderStatus.class);
        for (OrderStatus s : OrderStatus.values()) {
            byStatus.put(s, 0L);
        }
        orders.forEach(o -> byStatus.merge(o.getStatus(), 1L, Long::sum));
        BigDecimal amount = orders.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELADO)
                .map(CustomerOrder::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrdersSummary(orders.size(), byStatus, amount);
    }

    private CustomerOrder findForUpdate(Long id) {
        return repository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Pedido " + id + " no existe"));
    }
}
