package cl.duoc.pedidos360.orders.messaging.config;

import cl.duoc.pedidos360.orders.messaging.UndeliveredMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.amqp.autoconfigure.RabbitTemplateCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import tools.jackson.databind.json.JsonMapper;

/**
 * Configuración de mensajería del productor de pedidos. Toda la configuración RabbitMQ del microservicio
 * está aquí: los servicios de negocio no declaran exchanges ni colas.
 *
 * <pre>
 *  pedidos360.eventos (topic)     ◀── pedido.creado / pedido.estado.&lt;estado&gt;
 *  pedidos360.documentos (direct) ◀── documento.comprobante (ACEPTADO) / documento.guia-despacho (DESPACHADO)
 *  pedidos360.dlx (direct) --no-entregados--▶ pedidos360.no-entregados.dlq   (mensajes sin cola de destino)
 * </pre>
 *
 * Las colas de trabajo las declara su consumidor (ms-pedidos360-notifications); los exchanges se declaran
 * en ambos lados con la misma configuración, así el orden de arranque no importa.
 */
@Configuration
@EnableAsync // la publicación corre en otro hilo: la respuesta al usuario no espera al broker
@EnableConfigurationProperties(MessagingProperties.class)
public class RabbitMessagingConfig {

    private static final Logger log = LoggerFactory.getLogger(RabbitMessagingConfig.class);

    private final MessagingProperties props;

    public RabbitMessagingConfig(MessagingProperties props) {
        this.props = props;
    }

    /** Eventos de pedido. Topic: cada consumidor se suscribe con un patrón (pedido.#, pedido.estado.*...). */
    @Bean
    TopicExchange eventsExchange() {
        return ExchangeBuilder.topicExchange(props.exchanges().events()).durable(true).build();
    }

    /** Solicitudes de documentos. Direct: la clave indica exactamente qué documento se pide. */
    @Bean
    DirectExchange documentsExchange() {
        return ExchangeBuilder.directExchange(props.exchanges().documents()).durable(true).build();
    }

    /** Dead Letter Exchange compartida con los consumidores. */
    @Bean
    DirectExchange deadLetterExchange() {
        return ExchangeBuilder.directExchange(props.exchanges().deadLetter()).durable(true).build();
    }

    /** DLQ del productor: guarda los mensajes que el broker devolvió porque ninguna cola los recibió. */
    @Bean
    Queue undeliveredQueue() {
        return QueueBuilder.durable(props.queues().undelivered()).build();
    }

    @Bean
    Binding undeliveredBinding() {
        return BindingBuilder.bind(undeliveredQueue()).to(deadLetterExchange()).with(props.routingKeys().undelivered());
    }

    /** Los mensajes viajan en JSON (content-type application/json), con el mismo mapper de la API REST. */
    @Bean
    MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        return new JacksonJsonMessageConverter(jsonMapper);
    }

    /**
     * Ningún mensaje se pierde en silencio:
     * <ul>
     *   <li>confirm callback: el broker confirma (ack) o rechaza (nack) cada publicación; los nack se registran.</li>
     *   <li>returns callback: si el mensaje no llegó a ninguna cola (mandatory), se registra y se guarda en la DLQ.</li>
     * </ul>
     */
    @Bean
    RabbitTemplateCustomizer deliveryCallbacks(UndeliveredMessageHandler undelivered) {
        return template -> {
            template.setConfirmCallback((correlation, ack, cause) -> {
                if (!ack) {
                    log.error("[NO CONFIRMADO] El broker rechazó el mensaje {}: {}",
                            correlation == null ? "?" : correlation.getId(), cause);
                }
            });
            template.setReturnsCallback(undelivered::onReturned);
        };
    }
}
