package cl.duoc.pedidos360.orders;

import cl.duoc.pedidos360.orders.client.CatalogClient;
import cl.duoc.pedidos360.orders.client.CatalogClient.ProductInfo;
import cl.duoc.pedidos360.orders.streaming.contract.EventHeaders;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Productor Kafka de pedidos contra un broker embebido: contrato JSON, key, headers y orden del ciclo de vida.
 * RabbitMQ y catalog se simulan: este test solo mira el tópico pedidos360.pedidos.eventos.
 */
@SpringBootTest(properties = {
        "pedidos360.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@EmbeddedKafka(partitions = 3, topics = OrderEventStreamingTests.TOPIC)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OrderEventStreamingTests {

    static final String TOPIC = "pedidos360.pedidos.eventos";

    @Autowired
    MockMvc mvc;

    @Autowired
    EmbeddedKafkaBroker broker;

    @MockitoBean
    CatalogClient catalog;

    @MockitoBean
    RabbitTemplate rabbit;

    private final JsonMapper json = JsonMapper.builder().build();
    private Consumer<String, String> consumer;

    @BeforeEach
    void preparar() {
        when(catalog.getProduct(1L)).thenReturn(new ProductInfo(1L, "CAF-001", "Café", new BigDecimal("1000"), 10, true));
        when(catalog.getProduct(2L)).thenReturn(new ProductInfo(2L, "TE-002", "Té", new BigDecimal("500"), 10, true));
        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "prueba-" + System.nanoTime(), false);
        props.put("auto.offset.reset", "latest");
        consumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer())
                .createConsumer();
        broker.consumeFromAnEmbeddedTopic(consumer, TOPIC);
    }

    @AfterEach
    void cerrar() {
        consumer.close();
    }

    private ResultActions crearPedido() throws Exception {
        return mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"customerId":"user-1","customerName":"Ana","customerEmail":"ana@pedidos360.cl",
                 "items":[{"productId":1,"quantity":2},{"productId":2,"quantity":3}]}
                """));
    }

    private ResultActions cambiarEstado(String status) throws Exception {
        return mvc.perform(patch("/api/orders/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\",\"changedBy\":\"operador1\"}"));
    }

    private List<ConsumerRecord<String, String>> leer(int count) {
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 10_000;
        while (records.size() < count && System.currentTimeMillis() < deadline) {
            KafkaTestUtils.getRecords(consumer, Duration.ofMillis(500)).forEach(records::add);
        }
        return records;
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var h = record.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    @Test
    void crearPedidoPublicaElEventoConSusLineasYSinElCorreo() throws Exception {
        crearPedido().andExpect(status().isCreated());

        ConsumerRecord<String, String> record = leer(1).getFirst();
        assertThat(record.key()).isEqualTo("1");
        JsonNode event = json.readTree(record.value());
        assertThat(event.get("eventType").asString()).isEqualTo("PEDIDO_CREADO");
        assertThat(event.get("status").asString()).isEqualTo("CREADO");
        assertThat(event.get("previousStatus").isNull()).isTrue();
        assertThat(event.get("total").decimalValue()).isEqualByComparingTo("3500");
        assertThat(event.get("units").asInt()).isEqualTo(5);
        assertThat(event.get("items")).hasSize(2);
        assertThat(event.has("customerEmail")).isFalse();
        assertThat(header(record, EventHeaders.EVENT_TYPE)).isEqualTo("PEDIDO_CREADO");
        assertThat(header(record, EventHeaders.EVENT_ID)).isEqualTo(event.get("eventId").asString());
        assertThat(record.headers().lastHeader("__TypeId__")).isNull();
    }

    @Test
    void elCicloDeVidaDeUnPedidoQuedaEnUnaParticionYEnOrden() throws Exception {
        crearPedido();
        cambiarEstado("ACEPTADO").andExpect(status().isOk());
        cambiarEstado("EN_PREPARACION").andExpect(status().isOk());
        cambiarEstado("DESPACHADO").andExpect(status().isOk());

        List<ConsumerRecord<String, String>> records = leer(4);
        assertThat(records).hasSize(4);
        assertThat(records).extracting(ConsumerRecord::partition).containsOnly(records.getFirst().partition());
        assertThat(records).extracting(ConsumerRecord::offset).isSorted();
        List<String> estados = records.stream().map(r -> json.readTree(r.value()).get("status").asString()).toList();
        assertThat(estados).containsExactly("CREADO", "ACEPTADO", "EN_PREPARACION", "DESPACHADO");
        JsonNode ultimo = json.readTree(records.getLast().value());
        assertThat(ultimo.get("previousStatus").asString()).isEqualTo("EN_PREPARACION");
        assertThat(ultimo.get("actor").asString()).isEqualTo("operador1");
    }

    @Test
    void eliminarUnPedidoPublicaPedidoEliminadoConElUsuario() throws Exception {
        crearPedido();
        mvc.perform(delete("/api/orders/1").header("X-User-Name", "admin1")).andExpect(status().isNoContent());

        List<ConsumerRecord<String, String>> records = leer(2);
        JsonNode event = json.readTree(records.getLast().value());
        assertThat(event.get("eventType").asString()).isEqualTo("PEDIDO_ELIMINADO");
        assertThat(event.get("actor").asString()).isEqualTo("admin1");
        assertThat(event.get("status").asString()).isEqualTo("CREADO");
    }

    @Test
    void unaTransicionInvalidaNoPublicaNada() throws Exception {
        crearPedido();
        cambiarEstado("DESPACHADO").andExpect(status().isConflict());

        List<ConsumerRecord<String, String>> records = leer(2);
        assertThat(records).hasSize(1);
        assertThat(json.readTree(records.getFirst().value()).get("eventType").asString()).isEqualTo("PEDIDO_CREADO");
    }
}
