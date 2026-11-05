package cl.duoc.pedidos360.orders;

import cl.duoc.pedidos360.orders.client.CatalogClient;
import cl.duoc.pedidos360.orders.client.CatalogClient.ProductInfo;
import cl.duoc.pedidos360.orders.exception.BusinessRuleException;
import cl.duoc.pedidos360.orders.messaging.contract.DocumentRequestMessage;
import cl.duoc.pedidos360.orders.messaging.contract.OrderEventMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.net.ConnectException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Publicación de mensajes al crear y cambiar de estado un pedido. El RabbitTemplate se simula: se verifica
 * a qué exchange y con qué clave se publica, y que el pedido no se ve afectado si el broker no responde.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OrderMessagingTests {

    static final String EVENTS = "pedidos360.eventos";
    static final String DOCUMENTS = "pedidos360.documentos";
    static final long ASYNC_TIMEOUT_MS = 3000;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CatalogClient catalog;

    @MockitoBean
    RabbitTemplate rabbit;

    @BeforeEach
    void catalogo() {
        when(catalog.getProduct(1L)).thenReturn(new ProductInfo(1L, "CAF-001", "Café", new BigDecimal("1000"), 10, true));
    }

    private ResultActions crearPedido() throws Exception {
        return mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"customerId":"user-1","customerName":"Ana","customerEmail":"ana@pedidos360.cl",
                 "items":[{"productId":1,"quantity":2}]}
                """));
    }

    private ResultActions cambiarEstado(String status) throws Exception {
        return mvc.perform(patch("/api/orders/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\",\"changedBy\":\"operador@pedidos360.cl\"}"));
    }

    private <T> T publicado(String exchange, String routingKey, Class<T> type) {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(rabbit, timeout(ASYNC_TIMEOUT_MS)).convertAndSend(eq(exchange), eq(routingKey), payload.capture(),
                any(MessagePostProcessor.class), any(CorrelationData.class));
        assertThat(payload.getValue()).isInstanceOf(type);
        return type.cast(payload.getValue());
    }

    @Test
    void crearPedidoPublicaPedidoCreadoEnElExchangeTopic() throws Exception {
        crearPedido().andExpect(status().isCreated());

        OrderEventMessage event = publicado(EVENTS, "pedido.creado", OrderEventMessage.class);
        assertThat(event.eventType()).isEqualTo("PEDIDO_CREADO");
        assertThat(event.orderId()).isEqualTo(1L);
        assertThat(event.status()).isEqualTo("CREADO");
        assertThat(event.previousStatus()).isNull();
        assertThat(event.customerEmail()).isEqualTo("ana@pedidos360.cl");
        assertThat(event.total()).isEqualByComparingTo("2000");
    }

    @Test
    void aceptarPublicaElCambioDeEstadoYSolicitaElComprobante() throws Exception {
        crearPedido();
        cambiarEstado("ACEPTADO").andExpect(status().isOk());

        OrderEventMessage event = publicado(EVENTS, "pedido.estado.aceptado", OrderEventMessage.class);
        assertThat(event.previousStatus()).isEqualTo("CREADO");
        assertThat(event.changedBy()).isEqualTo("operador@pedidos360.cl");

        DocumentRequestMessage request = publicado(DOCUMENTS, "documento.comprobante", DocumentRequestMessage.class);
        assertThat(request.documentType()).isEqualTo("COMPROBANTE");
        assertThat(request.items()).singleElement().satisfies(line -> {
            assertThat(line.productName()).isEqualTo("Café");
            assertThat(line.quantity()).isEqualTo(2);
        });
    }

    @Test
    void despacharSolicitaLaGuiaDeDespacho() throws Exception {
        crearPedido();
        cambiarEstado("ACEPTADO");
        cambiarEstado("EN_PREPARACION");
        cambiarEstado("DESPACHADO").andExpect(status().isOk());

        publicado(EVENTS, "pedido.estado.en_preparacion", OrderEventMessage.class);
        DocumentRequestMessage guia = publicado(DOCUMENTS, "documento.guia-despacho", DocumentRequestMessage.class);
        assertThat(guia.documentType()).isEqualTo("GUIA_DESPACHO");
    }

    @Test
    void siLaTransaccionFallaNoSePublicaNada() throws Exception {
        crearPedido();
        verify(rabbit, timeout(ASYNC_TIMEOUT_MS)).convertAndSend(eq(EVENTS), eq("pedido.creado"), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
        doThrow(new BusinessRuleException("Stock insuficiente")).when(catalog).decreaseStock(anyList());

        cambiarEstado("ACEPTADO").andExpect(status().isConflict());

        verify(rabbit, after(500).never()).convertAndSend(eq(EVENTS), eq("pedido.estado.aceptado"), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
        verify(rabbit, never()).convertAndSend(eq(DOCUMENTS), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
    }

    @Test
    void conRabbitMqCaidoElPedidoSeCreaIgual() throws Exception {
        doThrow(new AmqpConnectException(new ConnectException("Connection refused")))
                .when(rabbit).convertAndSend(anyString(), anyString(), any(Object.class),
                        any(MessagePostProcessor.class), any(CorrelationData.class));

        crearPedido().andExpect(status().isCreated()).andExpect(jsonPath("$.status", is("CREADO")));
        cambiarEstado("ACEPTADO").andExpect(status().isOk()).andExpect(jsonPath("$.status", is("ACEPTADO")));

        verify(rabbit, timeout(ASYNC_TIMEOUT_MS).atLeast(3)).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
    }
}
