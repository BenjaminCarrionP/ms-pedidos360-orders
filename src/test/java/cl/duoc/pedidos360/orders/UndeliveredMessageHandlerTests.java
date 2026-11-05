package cl.duoc.pedidos360.orders;

import cl.duoc.pedidos360.orders.messaging.UndeliveredMessageHandler;
import cl.duoc.pedidos360.orders.messaging.config.MessagingProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.task.SyncTaskExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Los mensajes que el broker devuelve por no tener cola de destino terminan en la DLQ del productor. */
class UndeliveredMessageHandlerTests {

    RabbitTemplate rabbit;
    UndeliveredMessageHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        rabbit = mock(RabbitTemplate.class);
        ObjectProvider<RabbitTemplate> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(rabbit);
        MessagingProperties props = new MessagingProperties(
                new MessagingProperties.Exchanges("pedidos360.eventos", "pedidos360.documentos", "pedidos360.dlx"),
                new MessagingProperties.RoutingKeys("pedido.creado", "pedido.estado", "documento.comprobante",
                        "documento.guia-despacho", "no-entregados"),
                new MessagingProperties.Queues("pedidos360.no-entregados.dlq"));
        handler = new UndeliveredMessageHandler(provider, new SyncTaskExecutor(), props);
    }

    private static ReturnedMessage returned(String exchange, String routingKey) {
        MessageProperties props = new MessageProperties();
        props.setMessageId("msg-1");
        return new ReturnedMessage(new Message("{\"orderId\":1}".getBytes(), props), 312, "NO_ROUTE", exchange, routingKey);
    }

    @Test
    void mensajeSinColaSeGuardaEnLaDlqConSuOrigen() {
        handler.onReturned(returned("pedidos360.eventos", "pedido.creado"));

        ArgumentCaptor<Message> saved = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq("pedidos360.dlx"), eq("no-entregados"), saved.capture());
        MessageProperties props = saved.getValue().getMessageProperties();
        assertThat((String) props.getHeader(UndeliveredMessageHandler.ORIGINAL_EXCHANGE)).isEqualTo("pedidos360.eventos");
        assertThat((String) props.getHeader(UndeliveredMessageHandler.ORIGINAL_ROUTING_KEY)).isEqualTo("pedido.creado");
        assertThat((String) props.getHeader(UndeliveredMessageHandler.RETURN_REASON)).isEqualTo("NO_ROUTE");
        assertThat(saved.getValue().getBody()).isEqualTo("{\"orderId\":1}".getBytes());
    }

    @Test
    void siLaPropiaDlqNoExisteSoloSeRegistraParaEvitarUnCiclo() {
        handler.onReturned(returned("pedidos360.dlx", "no-entregados"));

        verifyNoInteractions(rabbit);
    }
}
