package cl.duoc.pedidos360.orders.event;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Quién originó la operación actual. El BFF ya validó el JWT y reenvía el usuario en el header X-User-Name;
 * sin ese header (llamadas internas o de prueba) se registra "sistema".
 */
public final class RequestActor {

    public static final String HEADER = "X-User-Name";
    public static final String SYSTEM = "sistema";

    private RequestActor() {
    }

    public static String current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            String user = attrs.getRequest().getHeader(HEADER);
            if (user != null && !user.isBlank()) {
                return user.length() > 150 ? user.substring(0, 150) : user;
            }
        }
        return SYSTEM;
    }
}
