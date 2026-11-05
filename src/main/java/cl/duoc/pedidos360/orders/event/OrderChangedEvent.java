package cl.duoc.pedidos360.orders.event;

import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Evento de dominio: un pedido se creó o cambió de estado. Lo publica {@code OrderService} con el
 * mecanismo de eventos de Spring (no sabe nada de RabbitMQ) y la capa de mensajería lo reenvía al broker
 * solo si la transacción se confirmó.
 *
 * @param previousStatus null cuando el pedido recién se crea
 */
public record OrderChangedEvent(
        Long orderId,
        String customerId,
        String customerName,
        String customerEmail,
        OrderStatus previousStatus,
        OrderStatus status,
        BigDecimal total,
        String changedBy,
        List<Line> items,
        Instant occurredAt) {

    public record Line(Long productId, String productName, Integer quantity, BigDecimal unitPrice, BigDecimal subtotal) {
    }

    /** Documentos que el negocio emite según el estado del pedido. */
    public enum OrderDocument { COMPROBANTE, GUIA_DESPACHO }

    public static OrderChangedEvent created(CustomerOrder order) {
        return of(order, null);
    }

    public static OrderChangedEvent statusChanged(CustomerOrder order, OrderStatus previous) {
        return of(order, previous);
    }

    public boolean isCreation() {
        return previousStatus == null;
    }

    /**
     * Regla de negocio: al ACEPTAR (stock ya descontado) se emite el comprobante de compra y al DESPACHAR,
     * la guía de despacho. El resto de los cambios no genera documentos.
     */
    public Optional<OrderDocument> requiredDocument() {
        if (isCreation()) {
            return Optional.empty();
        }
        return switch (status) {
            case ACEPTADO -> Optional.of(OrderDocument.COMPROBANTE);
            case DESPACHADO -> Optional.of(OrderDocument.GUIA_DESPACHO);
            default -> Optional.empty();
        };
    }

    private static OrderChangedEvent of(CustomerOrder o, OrderStatus previous) {
        List<Line> lines = o.getItems().stream()
                .map(i -> new Line(i.getProductId(), i.getProductName(), i.getQuantity(), i.getUnitPrice(),
                        i.getSubtotal()))
                .toList();
        return new OrderChangedEvent(o.getId(), o.getCustomerId(), o.getCustomerName(), o.getCustomerEmail(),
                previous, o.getStatus(), o.getTotal(), o.getLastChangedBy(), lines, Instant.now());
    }
}
