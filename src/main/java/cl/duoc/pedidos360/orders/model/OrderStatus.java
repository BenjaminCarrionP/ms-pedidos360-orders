package cl.duoc.pedidos360.orders.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Ciclo de vida del pedido:
 * CREADO → ACEPTADO → EN_PREPARACION → DESPACHADO → ENTREGADO,
 * con CANCELADO posible hasta antes de despachar.
 */
public enum OrderStatus {
    CREADO,
    ACEPTADO,
    EN_PREPARACION,
    DESPACHADO,
    ENTREGADO,
    CANCELADO;

    public Set<OrderStatus> allowedNext() {
        return switch (this) {
            case CREADO -> EnumSet.of(ACEPTADO, CANCELADO);
            case ACEPTADO -> EnumSet.of(EN_PREPARACION, CANCELADO);
            case EN_PREPARACION -> EnumSet.of(DESPACHADO, CANCELADO);
            case DESPACHADO -> EnumSet.of(ENTREGADO);
            case ENTREGADO, CANCELADO -> EnumSet.noneOf(OrderStatus.class);
        };
    }

    public boolean canTransitionTo(OrderStatus next) {
        return allowedNext().contains(next);
    }

    /** Estados en los que el stock ya fue descontado del catálogo. */
    public boolean stockReserved() {
        return this == ACEPTADO || this == EN_PREPARACION;
    }
}
