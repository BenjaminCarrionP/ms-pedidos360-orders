package cl.duoc.pedidos360.orders.messaging.contract;

import cl.duoc.pedidos360.orders.event.OrderChangedEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Mensaje publicado en pedidos360.eventos. Es el contrato con el consumidor
 * (ms-pedidos360-notifications): agregar campos es compatible, quitar o renombrar no.
 */
public record OrderEventMessage(
        String eventId,
        String eventType,
        Long orderId,
        String customerId,
        String customerName,
        String customerEmail,
        String previousStatus,
        String status,
        BigDecimal total,
        String changedBy,
        Instant occurredAt) {

    public static final String ORDER_CREATED = "PEDIDO_CREADO";
    public static final String ORDER_STATUS_CHANGED = "PEDIDO_ESTADO_CAMBIADO";

    public static OrderEventMessage from(OrderChangedEvent e) {
        return new OrderEventMessage(
                UUID.randomUUID().toString(),
                e.isCreation() ? ORDER_CREATED : ORDER_STATUS_CHANGED,
                e.orderId(),
                e.customerId(),
                e.customerName(),
                e.customerEmail(),
                e.previousStatus() == null ? null : e.previousStatus().name(),
                e.status().name(),
                e.total(),
                e.changedBy(),
                e.occurredAt());
    }
}
