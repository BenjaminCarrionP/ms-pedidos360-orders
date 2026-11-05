package cl.duoc.pedidos360.orders.messaging.contract;

import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent.OrderDocument;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Mensaje publicado en pedidos360.documentos para que ms-pedidos360-notifications genere un documento. */
public record DocumentRequestMessage(
        String requestId,
        String documentType,
        Long orderId,
        String customerId,
        String customerName,
        String customerEmail,
        BigDecimal total,
        List<Line> items,
        Instant requestedAt) {

    public record Line(String productName, Integer quantity, BigDecimal unitPrice, BigDecimal subtotal) {
    }

    public static DocumentRequestMessage from(OrderChangedEvent e, OrderDocument document) {
        return new DocumentRequestMessage(
                UUID.randomUUID().toString(),
                document.name(),
                e.orderId(),
                e.customerId(),
                e.customerName(),
                e.customerEmail(),
                e.total(),
                e.items().stream()
                        .map(i -> new Line(i.productName(), i.quantity(), i.unitPrice(), i.subtotal()))
                        .toList(),
                e.occurredAt());
    }
}
