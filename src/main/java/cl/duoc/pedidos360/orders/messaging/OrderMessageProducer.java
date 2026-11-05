package cl.duoc.pedidos360.orders.messaging;

import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent.OrderDocument;
import cl.duoc.pedidos360.orders.messaging.config.MessagingProperties;
import cl.duoc.pedidos360.orders.messaging.config.MessagingProperties.RoutingKeys;
import cl.duoc.pedidos360.orders.messaging.contract.DocumentRequestMessage;
import cl.duoc.pedidos360.orders.messaging.contract.OrderEventMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Locale;

/**
 * Productor RabbitMQ de pedidos. Escucha el evento de dominio {@link OrderChangedEvent} y publica:
 * <ul>
 *   <li>siempre, el evento en pedidos360.eventos (topic) con pedido.creado o pedido.estado.&lt;estado&gt;;</li>
 *   <li>si el cambio requiere un documento, la solicitud en pedidos360.documentos (direct).</li>
 * </ul>
 * Se ejecuta <b>después del commit</b> (si la transacción falla, no se publica nada) y en otro hilo
 * ({@code @Async}). Si RabbitMQ no está disponible, el error se registra y el pedido no se ve afectado:
 * la mensajería no cambia la lógica existente.
 */
@Component
public class OrderMessageProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderMessageProducer.class);

    private final RabbitTemplate rabbit;
    private final MessagingProperties props;

    public OrderMessageProducer(RabbitTemplate rabbit, MessagingProperties props) {
        this.rabbit = rabbit;
        this.props = props;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChangedEvent event) {
        OrderEventMessage message = OrderEventMessage.from(event);
        publish(props.exchanges().events(), eventRoutingKey(event), message.eventId(), message, event.orderId());

        event.requiredDocument().ifPresent(document -> {
            DocumentRequestMessage request = DocumentRequestMessage.from(event, document);
            publish(props.exchanges().documents(), documentRoutingKey(document), request.requestId(), request,
                    event.orderId());
        });
    }

    /** pedido.creado o pedido.estado.&lt;estado en minúsculas&gt; (ej.: pedido.estado.en_preparacion). */
    String eventRoutingKey(OrderChangedEvent event) {
        RoutingKeys keys = props.routingKeys();
        return event.isCreation() ? keys.orderCreated()
                : keys.orderStatusChanged() + "." + event.status().name().toLowerCase(Locale.ROOT);
    }

    String documentRoutingKey(OrderDocument document) {
        return switch (document) {
            case COMPROBANTE -> props.routingKeys().receipt();
            case GUIA_DESPACHO -> props.routingKeys().dispatchGuide();
        };
    }

    private void publish(String exchange, String routingKey, String messageId, Object payload, Long orderId) {
        try {
            rabbit.convertAndSend(exchange, routingKey, payload, m -> {
                m.getMessageProperties().setMessageId(messageId);
                return m;
            }, new CorrelationData(messageId));
            log.info("[PUBLICADO] pedido #{} {} --{}--> messageId={}", orderId, exchange, routingKey, messageId);
        } catch (AmqpException ex) {
            // El pedido ya está guardado: una falla del broker no revierte ni bloquea la operación del usuario.
            log.error("[NO PUBLICADO] pedido #{} {} --{}-- messageId={}: {}", orderId, exchange, routingKey,
                    messageId, ex.getMessage());
        }
    }
}
