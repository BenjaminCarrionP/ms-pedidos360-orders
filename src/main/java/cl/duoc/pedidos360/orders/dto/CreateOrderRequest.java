package cl.duoc.pedidos360.orders.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * Pedido nuevo. Los datos del cliente los completa el BFF a partir del JWT,
 * nunca el frontend, para que nadie pueda crear pedidos a nombre de otro.
 */
public record CreateOrderRequest(
        @NotBlank @Size(max = 64) String customerId,
        @Size(max = 150) String customerName,
        @Size(max = 150) String customerEmail,
        @Size(max = 500) String notes,
        @NotEmpty List<@Valid Item> items) {

    public record Item(@NotNull Long productId, @NotNull @Positive @Max(1000) Integer quantity) {
    }
}
