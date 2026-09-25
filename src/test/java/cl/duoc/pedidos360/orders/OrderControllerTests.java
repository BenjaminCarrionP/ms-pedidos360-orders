package cl.duoc.pedidos360.orders;

import cl.duoc.pedidos360.orders.client.CatalogClient;
import cl.duoc.pedidos360.orders.client.CatalogClient.ProductInfo;
import cl.duoc.pedidos360.orders.exception.BusinessRuleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Cada contexto usa su propia base H2 limpia para que los IDs sean predecibles.
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OrderControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CatalogClient catalog;

    @BeforeEach
    void catalogo() {
        when(catalog.getProduct(1L)).thenReturn(new ProductInfo(1L, "CAF-001", "Café", new BigDecimal("1000"), 10, true));
        when(catalog.getProduct(2L)).thenReturn(new ProductInfo(2L, "TE-002", "Té", new BigDecimal("500"), 10, true));
    }

    private ResultActions crearPedido(String customerId) throws Exception {
        return mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"customerId":"%s","customerName":"Cliente Demo","items":[
                  {"productId":1,"quantity":2},{"productId":2,"quantity":3}]}
                """.formatted(customerId)));
    }

    private ResultActions cambiarEstado(int id, String status) throws Exception {
        return mvc.perform(patch("/api/orders/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\",\"changedBy\":\"operador@demo\"}"));
    }

    @Test
    void creaPedidoEnEstadoCreadoConTotalCalculado() throws Exception {
        crearPedido("user-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("CREADO")))
                .andExpect(jsonPath("$.total").value(3500.0))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.allowedNextStatuses", containsInAnyOrder("ACEPTADO", "CANCELADO")));
    }

    @Test
    void noSePuedeDespacharSinAceptar() throws Exception {
        crearPedido("user-1");
        cambiarEstado(1, "DESPACHADO")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("Transición inválida")));
        verify(catalog, never()).decreaseStock(anyList());
    }

    @Test
    void aceptarDescuentaStockYPermiteAvanzar() throws Exception {
        crearPedido("user-1");
        cambiarEstado(1, "ACEPTADO").andExpect(status().isOk()).andExpect(jsonPath("$.status", is("ACEPTADO")));
        verify(catalog).decreaseStock(anyList());
        cambiarEstado(1, "EN_PREPARACION").andExpect(status().isOk());
        cambiarEstado(1, "DESPACHADO").andExpect(status().isOk());
        cambiarEstado(1, "ENTREGADO").andExpect(status().isOk()).andExpect(jsonPath("$.allowedNextStatuses", empty()));
    }

    @Test
    void sinStockElPedidoNoCambiaDeEstado() throws Exception {
        doThrow(new BusinessRuleException("Stock insuficiente para Café")).when(catalog).decreaseStock(anyList());
        crearPedido("user-1");
        cambiarEstado(1, "ACEPTADO")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("Stock insuficiente")));
        mvc.perform(get("/api/orders/1")).andExpect(jsonPath("$.status", is("CREADO")));
    }

    @Test
    void cancelarPedidoAceptadoReponeStock() throws Exception {
        crearPedido("user-1");
        cambiarEstado(1, "ACEPTADO");
        cambiarEstado(1, "CANCELADO").andExpect(status().isOk());
        verify(catalog).increaseStock(anyList());
    }

    @Test
    void filtraPedidosPorCliente() throws Exception {
        crearPedido("user-1");
        crearPedido("user-2");
        crearPedido("user-1");
        mvc.perform(get("/api/orders").param("customerId", "user-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/orders/summary").param("customerId", "user-2"))
                .andExpect(jsonPath("$.totalOrders", is(1)))
                .andExpect(jsonPath("$.byStatus.CREADO", is(1)));
    }

    @Test
    void estadoDesconocidoDevuelve400() throws Exception {
        crearPedido("user-1");
        cambiarEstado(1, "VOLANDO").andExpect(status().isBadRequest());
    }

    @Test
    void pedidoSinItemsDevuelve400() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"u\",\"items\":[]}"))
                .andExpect(status().isBadRequest());
        verify(catalog, never()).getProduct(any());
    }
}
