package cl.duoc.pedidos360.orders.streaming.config;

import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente Kafka de pedidos (productor). Las propiedades de conexión, confiabilidad y rendimiento están en
 * application.yml ({@code spring.kafka.producer.*}); aquí solo se fijan los serializadores:
 * <ul>
 *   <li>key: {@link StringSerializer} con el id del pedido. Misma key = misma partición = los eventos de un
 *   pedido (CREADO → ACEPTADO → ... → ENTREGADO) se consumen en el orden en que ocurrieron;</li>
 *   <li>value: {@link JacksonJsonSerializer} con el mismo JsonMapper de la API REST (fechas ISO-8601) y sin
 *   headers de tipo Java: el contrato es el JSON, no la clase del productor, así los consumidores (otros
 *   microservicios, otros paquetes) lo leen con su propio DTO.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(StreamingProperties.class)
public class KafkaStreamingConfig {

    @Bean
    DefaultKafkaProducerFactoryCustomizer jsonValueSerializer(JsonMapper jsonMapper) {
        return factory -> {
            @SuppressWarnings("unchecked")
            DefaultKafkaProducerFactory<String, Object> typed = (DefaultKafkaProducerFactory<String, Object>) factory;
            typed.setKeySerializer(new StringSerializer());
            typed.setValueSerializer(new JacksonJsonSerializer<>(jsonMapper).noTypeInfo());
        };
    }
}
