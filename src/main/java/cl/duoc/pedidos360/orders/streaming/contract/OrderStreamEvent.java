package cl.duoc.pedidos360.orders.streaming.contract;

import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.event.OrderDeletedEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Evento publicado en pedidos360.pedidos.eventos (key = orderId). Es el contrato con los consumidores
 * (ms-pedidos360-reporting y ms-pedidos360-audit): agregar campos es compatible, quitar o renombrar no
 * (si fuera necesario, se sube {@code schemaVersion}).
 * <p>
 * A diferencia del mensaje de RabbitMQ (pensado para notificar al cliente), este evento describe el pedido
 * para analizarlo: incluye las líneas (productos y cantidades) para las métricas de ventas y <b>no</b> incluye
 * el correo del cliente, porque reportería y auditoría no lo necesitan (minimización de datos personales).
 *
 * @param eventId        identificador único: los consumidores lo usan para no procesar dos veces (idempotencia)
 * @param eventType      PEDIDO_CREADO, PEDIDO_ESTADO_CAMBIADO o PEDIDO_ELIMINADO
 * @param previousStatus estado anterior (null al crear)
 * @param status         estado nuevo (en PEDIDO_ELIMINADO, el estado que tenía al eliminarse)
 * @param units          total de unidades del pedido
 * @param actor          usuario que originó el cambio
 * @param source         microservicio que emitió el evento
 * @param occurredAt     cuándo ocurrió (UTC); permite medir la latencia de punta a punta
 */
public record OrderStreamEvent(
        int schemaVersion,
        String eventId,
        String eventType,
        Long orderId,
        String customerId,
        String customerName,
        String previousStatus,
        String status,
        BigDecimal total,
        int units,
        List<Line> items,
        String actor,
        String source,
        Instant occurredAt) {

    public static final int SCHEMA_VERSION = 1;
    public static final String SOURCE = "ms-pedidos360-orders";
    public static final String ORDER_CREATED = "PEDIDO_CREADO";
    public static final String ORDER_STATUS_CHANGED = "PEDIDO_ESTADO_CAMBIADO";
    public static final String ORDER_DELETED = "PEDIDO_ELIMINADO";

    public record Line(Long productId, String productName, Integer quantity, BigDecimal unitPrice,
                       BigDecimal subtotal) {
    }

    public static OrderStreamEvent from(OrderChangedEvent e) {
        List<Line> lines = e.items().stream()
                .map(l -> new Line(l.productId(), l.productName(), l.quantity(), l.unitPrice(), l.subtotal()))
                .toList();
        int units = lines.stream().mapToInt(Line::quantity).sum();
        return new OrderStreamEvent(SCHEMA_VERSION, UUID.randomUUID().toString(),
                e.isCreation() ? ORDER_CREATED : ORDER_STATUS_CHANGED, e.orderId(), e.customerId(), e.customerName(),
                e.previousStatus() == null ? null : e.previousStatus().name(), e.status().name(), e.total(), units,
                lines, e.changedBy(), SOURCE, e.occurredAt());
    }

    public static OrderStreamEvent from(OrderDeletedEvent e) {
        return new OrderStreamEvent(SCHEMA_VERSION, UUID.randomUUID().toString(), ORDER_DELETED, e.orderId(),
                e.customerId(), e.customerName(), e.status().name(), e.status().name(), e.total(), 0, List.of(),
                e.deletedBy(), SOURCE, e.occurredAt());
    }
}
