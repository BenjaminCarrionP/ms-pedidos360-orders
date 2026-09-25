package cl.duoc.pedidos360.orders.dto;

import cl.duoc.pedidos360.orders.model.OrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StatusChangeRequest(@NotNull OrderStatus status, @Size(max = 150) String changedBy) {
}
