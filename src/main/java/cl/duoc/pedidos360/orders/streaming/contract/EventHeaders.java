package cl.duoc.pedidos360.orders.streaming.contract;

/**
 * Headers Kafka que acompañan a cada evento. Permiten filtrar o enrutar sin deserializar el cuerpo y, en un
 * tombstone (valor null), son la única fuente del tipo de evento y del usuario que lo originó.
 */
public final class EventHeaders {

    public static final String EVENT_ID = "pedidos360-event-id";
    public static final String EVENT_TYPE = "pedidos360-event-type";
    public static final String SOURCE = "pedidos360-source";
    public static final String ACTOR = "pedidos360-actor";
    public static final String SCHEMA_VERSION = "pedidos360-schema-version";

    private EventHeaders() {
    }
}
