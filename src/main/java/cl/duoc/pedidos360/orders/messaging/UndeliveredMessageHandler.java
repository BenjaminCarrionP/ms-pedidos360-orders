package cl.duoc.pedidos360.orders.messaging;

import cl.duoc.pedidos360.orders.messaging.config.MessagingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/**
 * Mensajes publicados que el broker no pudo entregar a ninguna cola (por ejemplo, porque el consumidor
 * todavía no declaró la suya). Se registran en el log y se guardan en la DLQ del productor
 * ({@code pedidos360.no-entregados.dlq}) con el exchange y la clave originales, para reprocesarlos.
 */
@Component
public class UndeliveredMessageHandler {

    public static final String ORIGINAL_EXCHANGE = "x-original-exchange";
    public static final String ORIGINAL_ROUTING_KEY = "x-original-routing-key";
    public static final String RETURN_REASON = "x-return-reason";

    private static final Logger log = LoggerFactory.getLogger(UndeliveredMessageHandler.class);

    private final ObjectProvider<RabbitTemplate> rabbit;
    private final TaskExecutor executor;
    private final MessagingProperties props;

    public UndeliveredMessageHandler(ObjectProvider<RabbitTemplate> rabbit,
                                     @Qualifier("applicationTaskExecutor") TaskExecutor executor,
                                     MessagingProperties props) {
        this.rabbit = rabbit;
        this.executor = executor;
        this.props = props;
    }

    /** Callback de RabbitMQ (publisher returns). */
    public void onReturned(ReturnedMessage returned) {
        log.error("[NO ENTREGADO] {} --{}--> ninguna cola recibió el mensaje ({} {}) messageId={}",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyCode(), returned.getReplyText(),
                returned.getMessage().getMessageProperties().getMessageId());
        if (props.exchanges().deadLetter().equals(returned.getExchange())) {
            return; // la propia DLQ no existe: solo queda el registro en el log (evita un ciclo)
        }
        // El callback corre en el hilo de la conexión AMQP: se publica desde otro hilo.
        executor.execute(() -> saveInDeadLetterQueue(returned));
    }

    void saveInDeadLetterQueue(ReturnedMessage returned) {
        Message copy = MessageBuilder.fromMessage(returned.getMessage())
                .setHeader(ORIGINAL_EXCHANGE, returned.getExchange())
                .setHeader(ORIGINAL_ROUTING_KEY, returned.getRoutingKey())
                .setHeader(RETURN_REASON, returned.getReplyText())
                .build();
        try {
            rabbit.getObject().send(props.exchanges().deadLetter(), props.routingKeys().undelivered(), copy);
            log.warn("[DLQ] Mensaje no entregado guardado en {}", props.queues().undelivered());
        } catch (AmqpException ex) {
            log.error("[DLQ] No se pudo guardar el mensaje no entregado en {}: {}",
                    props.queues().undelivered(), ex.getMessage());
        }
    }
}
