package cl.duoc.pedidos360.orders.messaging.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Nombres de exchanges, claves de enrutamiento y colas, centralizados en application.yml
 * (prefijo {@code pedidos360.messaging}). El productor los lee de aquí; no hay nombres escritos en el código.
 */
@Validated
@ConfigurationProperties(prefix = "pedidos360.messaging")
public record MessagingProperties(
        @Valid @NotNull Exchanges exchanges,
        @Valid @NotNull RoutingKeys routingKeys,
        @Valid @NotNull Queues queues) {

    /**
     * @param events     topic donde se publican los eventos de pedido
     * @param documents  direct donde se solicitan documentos
     * @param deadLetter DLX compartida: aquí llegan también los mensajes que el broker no pudo enrutar
     */
    public record Exchanges(@NotBlank String events, @NotBlank String documents, @NotBlank String deadLetter) {
    }

    /**
     * @param orderCreated       pedido nuevo
     * @param orderStatusChanged prefijo de los cambios de estado: se completa con el estado (pedido.estado.aceptado)
     * @param receipt            solicitud de comprobante de compra
     * @param dispatchGuide      solicitud de guía de despacho
     * @param undelivered        clave con que los mensajes no enrutables llegan a su DLQ
     */
    public record RoutingKeys(@NotBlank String orderCreated, @NotBlank String orderStatusChanged,
                              @NotBlank String receipt, @NotBlank String dispatchGuide,
                              @NotBlank String undelivered) {
    }

    /** @param undelivered DLQ de los mensajes que el broker devolvió por no tener cola de destino */
    public record Queues(@NotBlank String undelivered) {
    }
}
