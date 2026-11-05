package cl.duoc.pedidos360.orders;

import cl.duoc.pedidos360.orders.client.CatalogClient;
import cl.duoc.pedidos360.orders.client.CatalogClient.ProductInfo;
import cl.duoc.pedidos360.orders.dto.CreateOrderRequest;
import cl.duoc.pedidos360.orders.exception.BusinessRuleException;
import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderStatus;
import cl.duoc.pedidos360.orders.repository.OrderRepository;
import cl.duoc.pedidos360.orders.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/**
 * Dos operadores (o un doble clic) intentan aceptar el mismo pedido al mismo tiempo. Solo uno debe lograrlo:
 * el stock se descuenta una sola vez y el otro recibe un conflicto (409).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
class OrderConcurrencyTests {

    @Autowired
    OrderService service;

    @Autowired
    OrderRepository repository;

    @MockitoBean
    CatalogClient catalog;

    @MockitoBean
    RabbitTemplate rabbit;

    @Test
    void dosAceptacionesSimultaneasDescuentanElStockUnaSolaVez() throws Exception {
        when(catalog.getProduct(1L)).thenReturn(new ProductInfo(1L, "AZU-003", "Azúcar", new BigDecimal("1890"), 60, true));
        CustomerOrder order = service.create(new CreateOrderRequest("user-1", "Ana", "ana@pedidos360.cl", null,
                List.of(new CreateOrderRequest.Item(1L, 2))));
        // El descuento en catalog tarda (como una llamada HTTP real), lo que deja la ventana para la carrera.
        doAnswer(inv -> {
            Thread.sleep(300);
            return null;
        }).when(catalog).decreaseStock(anyList());

        CountDownLatch start = new CountDownLatch(1);
        Callable<String> accept = () -> {
            start.await();
            try {
                service.changeStatus(order.getId(), OrderStatus.ACEPTADO, "operador");
                return "200";
            } catch (BusinessRuleException | ConcurrencyFailureException ex) {
                return "409";
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(accept);
            Future<String> second = pool.submit(accept);
            start.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("200", "409");
        } finally {
            pool.shutdownNow();
        }
        verify(catalog, times(1)).decreaseStock(anyList());
        assertThat(repository.findById(order.getId())).get()
                .extracting(CustomerOrder::getStatus).isEqualTo(OrderStatus.ACEPTADO);
    }
}
