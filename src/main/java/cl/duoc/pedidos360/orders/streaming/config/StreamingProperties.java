package cl.duoc.pedidos360.orders.streaming.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Streaming con Kafka (prefijo {@code pedidos360.kafka} en application.yml). La creación y configuración del
 * tópico (particiones, réplicas, retención) es responsabilidad de ms-pedidos360-kafka-admin.
 *
 * @param ordersTopic tópico con el ciclo de vida de los pedidos (key = orderId)
 */
@Validated
@ConfigurationProperties(prefix = "pedidos360.kafka")
public record StreamingProperties(@NotBlank String ordersTopic) {
}
