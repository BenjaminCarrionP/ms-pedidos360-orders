package cl.duoc.pedidos360.orders.exception;

/** Un servicio del que dependemos (catalog) no está disponible: se responde 503. */
public class DependencyUnavailableException extends RuntimeException {
    public DependencyUnavailableException(String message) {
        super(message);
    }
}
