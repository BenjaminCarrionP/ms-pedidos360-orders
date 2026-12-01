package cl.duoc.pedidos360.orders.streaming;

import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.event.OrderDeletedEvent;
import cl.duoc.pedidos360.orders.streaming.config.StreamingProperties;
import cl.duoc.pedidos360.orders.streaming.contract.EventHeaders;
import cl.duoc.pedidos360.orders.streaming.contract.OrderStreamEvent;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * Productor Kafka de pedidos: publica el ciclo de vida de cada pedido en pedidos360.pedidos.eventos.
 * <p>
 * Convive con el productor de RabbitMQ ({@code OrderMessageProducer}) sin tocarlo: ambos escuchan el mismo
 * evento de dominio. RabbitMQ entrega <i>trabajo</i> (notificar al cliente, generar un documento: cada mensaje
 * lo procesa un consumidor y desaparece de la cola); Kafka guarda el <i>historial</i> de eventos para que
 * varios grupos de consumidores (reportería, auditoría) lo lean a su ritmo, e incluso lo relean.
 * <ul>
 *   <li><b>key = orderId</b>: todos los eventos de un pedido van a la misma partición, en orden;</li>
 *   <li>se ejecuta <b>después del commit</b> y en otro hilo: si la transacción se revierte no se publica nada, y
 *   si Kafka no está disponible el error se registra sin afectar la operación del usuario.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "pedidos360.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OrderEventProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventProducer.class);

    private final KafkaTemplate<String, Object> kafka;
    private final StreamingProperties props;

    public OrderEventProducer(KafkaTemplate<String, Object> kafka, StreamingProperties props) {
        this.kafka = kafka;
        this.props = props;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChangedEvent event) {
        publish(OrderStreamEvent.from(event));
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderDeleted(OrderDeletedEvent event) {
        publish(OrderStreamEvent.from(event));
    }

    CompletableFuture<?> publish(OrderStreamEvent event) {
        String key = String.valueOf(event.orderId());
        ProducerRecord<String, Object> record = new ProducerRecord<>(props.ordersTopic(), key, event);
        header(record, EventHeaders.EVENT_ID, event.eventId());
        header(record, EventHeaders.EVENT_TYPE, event.eventType());
        header(record, EventHeaders.SOURCE, event.source());
        header(record, EventHeaders.ACTOR, event.actor());
        header(record, EventHeaders.SCHEMA_VERSION, String.valueOf(event.schemaVersion()));
        try {
            return kafka.send(record).whenComplete((result, ex) -> {
                if (ex == null) {
                    var meta = result.getRecordMetadata();
                    log.info("[KAFKA PUBLICADO] {} pedido #{} {} -> {}-{}@{} eventId={}", event.eventType(), key,
                            event.status(), meta.topic(), meta.partition(), meta.offset(), event.eventId());
                } else {
                    log.error("[KAFKA NO PUBLICADO] {} pedido #{} eventId={}: {}", event.eventType(), key,
                            event.eventId(), ex.getMessage());
                }
            });
        } catch (RuntimeException ex) {
            // Sin metadata del clúster en max.block.ms (brokers caídos): el pedido ya está guardado.
            log.error("[KAFKA NO PUBLICADO] {} pedido #{} eventId={}: {}", event.eventType(), key, event.eventId(),
                    ex.getMessage());
            return CompletableFuture.failedFuture(ex);
        }
    }

    private static void header(ProducerRecord<String, Object> record, String name, String value) {
        if (value != null) {
            record.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
        }
    }
}
