package cl.duoc.pedidos360.orders.dto;

import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderItem;
import cl.duoc.pedidos360.orders.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public record OrderResponse(
        Long id,
        String customerId,
        String customerName,
        String customerEmail,
        OrderStatus status,
        Set<OrderStatus> allowedNextStatuses,
        BigDecimal total,
        String notes,
        String lastChangedBy,
        Instant createdAt,
        Instant updatedAt,
        List<Item> items) {

    public record Item(Long id, Long productId, String productName, BigDecimal unitPrice, Integer quantity,
                       BigDecimal subtotal) {
        static Item from(OrderItem i) {
            return new Item(i.getId(), i.getProductId(), i.getProductName(), i.getUnitPrice(), i.getQuantity(),
                    i.getSubtotal());
        }
    }

    public static OrderResponse from(CustomerOrder o) {
        return new OrderResponse(o.getId(), o.getCustomerId(), o.getCustomerName(), o.getCustomerEmail(),
                o.getStatus(), o.getStatus().allowedNext(), o.getTotal(), o.getNotes(), o.getLastChangedBy(),
                o.getCreatedAt(), o.getUpdatedAt(), o.getItems().stream().map(Item::from).toList());
    }
}
