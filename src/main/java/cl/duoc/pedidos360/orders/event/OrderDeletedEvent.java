package cl.duoc.pedidos360.orders.event;

import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Evento de dominio: un Administrador eliminó un pedido (solo se permite en CREADO o CANCELADO). No genera
 * mensajes de RabbitMQ (no hay nada que notificar ni documentos que emitir), pero sí un evento de streaming:
 * reportería debe sacarlo de sus métricas y auditoría registrar quién lo eliminó.
 */
public record OrderDeletedEvent(Long orderId, String customerId, String customerName, OrderStatus status,
                                BigDecimal total, String deletedBy, Instant occurredAt) {

    public static OrderDeletedEvent of(CustomerOrder order, String deletedBy) {
        return new OrderDeletedEvent(order.getId(), order.getCustomerId(), order.getCustomerName(), order.getStatus(),
                order.getTotal(), deletedBy, Instant.now());
    }
}
