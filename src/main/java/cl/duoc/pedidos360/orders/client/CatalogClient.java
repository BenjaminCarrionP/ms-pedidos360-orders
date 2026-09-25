package cl.duoc.pedidos360.orders.client;

import cl.duoc.pedidos360.orders.exception.BusinessRuleException;
import cl.duoc.pedidos360.orders.exception.DependencyUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Cliente HTTP hacia ms-pedidos360-catalog. Orders coordina el stock:
 * lo descuenta al aceptar un pedido y lo repone si un pedido aceptado se cancela.
 */
@Component
public class CatalogClient {

    public record ProductInfo(Long id, String sku, String name, BigDecimal price, Integer stock, Boolean active) {
    }

    public record StockItem(Long productId, Integer quantity) {
    }

    record StockMovement(List<StockItem> items) {
    }

    record CatalogError(String message) {
    }

    private final RestClient rest;

    public CatalogClient(RestClient.Builder builder, @Value("${catalog.base-url}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.rest = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    public ProductInfo getProduct(Long id) {
        return call(() -> rest.get().uri("/api/catalog/products/{id}", id).retrieve().body(ProductInfo.class));
    }

    public void decreaseStock(List<StockItem> items) {
        call(() -> rest.post().uri("/api/catalog/stock/decrease").body(new StockMovement(items)).retrieve().toBodilessEntity());
    }

    public void increaseStock(List<StockItem> items) {
        call(() -> rest.post().uri("/api/catalog/stock/increase").body(new StockMovement(items)).retrieve().toBodilessEntity());
    }

    private <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                throw new BusinessRuleException(messageOf(ex));
            }
            throw new DependencyUnavailableException("Catálogo respondió " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            throw new DependencyUnavailableException("No fue posible contactar al servicio de catálogo");
        }
    }

    private static String messageOf(RestClientResponseException ex) {
        try {
            CatalogError error = ex.getResponseBodyAs(CatalogError.class);
            if (error != null && error.message() != null) {
                return error.message();
            }
        } catch (RuntimeException ignored) {
            // cuerpo no JSON: se usa el mensaje genérico
        }
        return ex.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND) ? "Producto no encontrado en el catálogo"
                : "El catálogo rechazó la operación";
    }
}
