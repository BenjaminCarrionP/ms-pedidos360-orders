package cl.duoc.pedidos360.orders.exception;

/** Violación de una regla de negocio: se responde 409 Conflict. */
public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) {
        super(message);
    }
}
