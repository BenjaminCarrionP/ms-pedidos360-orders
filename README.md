# ms-pedidos360-orders

Microservicio de **pedidos** de Pedidos360 (DSY1107 · Desarrollo Cloud Native I): CRUD de pedidos,
máquina de estados y coordinación de stock con `ms-pedidos360-catalog`. Persiste en PostgreSQL
(esquema `orders`, tablas `orders` y `order_items`). Solo lo llama el BFF por la red interna.

## Máquina de estados

```
CREADO ──▶ ACEPTADO ──▶ EN_PREPARACION ──▶ DESPACHADO ──▶ ENTREGADO
   │           │               │
   └───────────┴───────────────┴──▶ CANCELADO
```

- No se puede **despachar sin aceptar**: cualquier transición fuera del diagrama responde **409** con
  el detalle de las transiciones permitidas.
- Al **aceptar** se descuenta el stock en `catalog` (en una sola operación atómica). Si no alcanza, el
  pedido sigue en `CREADO` y se responde 409.
- Al **cancelar** un pedido que ya había descontado stock (`ACEPTADO` o `EN_PREPARACION`), el stock se repone.
- Nombre y precio de cada producto se copian al crear el pedido, para conservar el valor histórico.

## API interna

| Método | Ruta | Descripción |
|---|---|---|
| GET | `/api/orders?customerId=&status=` | Lista (filtros opcionales) |
| GET | `/api/orders/summary?customerId=` | Conteo por estado y monto total |
| GET | `/api/orders/{id}` | Detalle, incluye `allowedNextStatuses` |
| POST | `/api/orders` | Crea en estado CREADO |
| PATCH | `/api/orders/{id}/status` | Cambia el estado según las reglas |
| DELETE | `/api/orders/{id}` | Solo pedidos en CREADO o CANCELADO |

Errores en JSON: 400 (validación), 404 (no existe), 409 (regla de negocio), 503 (catalog no disponible).

## Mensajería (RabbitMQ)

Orders es **productor**. Cuando un pedido se crea o cambia de estado, `OrderService` publica un evento de
dominio de Spring (`OrderChangedEvent`); `OrderMessageProducer` lo envía a RabbitMQ **después del commit** y
en otro hilo (`@TransactionalEventListener` + `@Async`):

| Cuándo | Exchange | Clave | Lo consume |
|---|---|---|---|
| Pedido creado | `pedidos360.eventos` (topic) | `pedido.creado` | notificaciones al cliente |
| Cambio de estado | `pedidos360.eventos` (topic) | `pedido.estado.<estado>` (ej. `pedido.estado.aceptado`) | notificaciones al cliente |
| Pedido ACEPTADO | `pedidos360.documentos` (direct) | `documento.comprobante` | genera el comprobante |
| Pedido DESPACHADO | `pedidos360.documentos` (direct) | `documento.guia-despacho` | genera la guía de despacho |

- Los nombres están en `application.yml` (`pedidos360.messaging`, `MessagingProperties`) y los exchanges se
  declaran en `messaging/config/RabbitMessagingConfig`. El servicio de negocio no conoce RabbitMQ.
- **No afecta la lógica existente**: si la transacción falla no se publica nada, y si RabbitMQ no responde
  el error queda en el log (`[NO PUBLICADO]`) y el pedido sigue igual. La salud del servicio
  (`/actuator/health`) no depende del broker.
- **Mensajes no entregados**: el broker confirma cada publicación (publisher confirms) y devuelve los que no
  llegan a ninguna cola (`mandatory`); esos se registran (`[NO ENTREGADO]`) y se guardan en
  `pedidos360.no-entregados.dlq` con el exchange y la clave originales (`UndeliveredMessageHandler`).

## Ejecutar en local

Requiere JDK 21. Sin perfil usa H2 en memoria (modo PostgreSQL); necesita `catalog` en el 8082.

```bash
./mvnw spring-boot:run
```

En la nube: `SPRING_PROFILES_ACTIVE=postgres` con `DB_URL`, `DB_USERNAME` y `DB_PASSWORD`
(ver `application-postgres.yml`). `CATALOG_URL` apunta al microservicio de catálogo y
`RABBITMQ_ADDRESSES`, `RABBITMQ_USERNAME` y `RABBITMQ_PASSWORD` al clúster RabbitMQ.

## Pruebas

```bash
./mvnw test
```

`OrderControllerTests` (8), con `catalog` simulado: creación con total calculado, "no se puede
despachar sin aceptar", flujo completo hasta ENTREGADO, stock insuficiente (el pedido no cambia),
cancelación con reposición de stock, filtro por cliente, estado inválido y pedido vacío. Corren sin
RabbitMQ: demuestran que la mensajería no cambia el comportamiento existente.

`OrderMessagingTests` (5): pedido creado y cambios de estado publicados con su clave, comprobante al
aceptar, guía al despachar, nada publicado si la transacción falla y pedido intacto con el broker caído.
`UndeliveredMessageHandlerTests` (2): los mensajes devueltos por el broker terminan en la DLQ.
`OrderConcurrencyTests` (1): dos aceptaciones simultáneas del mismo pedido (doble clic): una responde 200,
la otra 409, y el stock se descuenta una sola vez.

## Concurrencia

Los cambios de estado y la eliminación leen el pedido con `SELECT … FOR UPDATE`
(`OrderRepository.findByIdForUpdate`): si dos operaciones llegan a la vez, la segunda espera a que la primera
confirme y ve el estado nuevo, así que no puede repetir la transición. Si la espera se agota, responde 409.

## Streaming con Kafka (EP5)

La mensajería con RabbitMQ no cambia. Además, `streaming/OrderEventProducer` escucha el **mismo** evento de dominio
(`OrderChangedEvent`, y `OrderDeletedEvent` al eliminar) y publica el ciclo de vida del pedido en
**`pedidos360.pedidos.eventos`** (3 particiones, 3 réplicas, retención 7 días).

- **RabbitMQ**: trabajo puntual (notificar al cliente, generar un documento). Cada mensaje lo procesa un
  consumidor y desaparece de la cola.
- **Kafka**: historial de eventos. Varios consumer groups (reportería, auditoría) lo leen por separado, a su ritmo,
  y lo pueden releer.

| Aspecto | Cómo |
|---|---|
| Key | `orderId`: CREADO → ACEPTADO → … → ENTREGADO de un pedido quedan en la misma partición, en orden. |
| Valor | DTO `OrderStreamEvent` en JSON: `eventId`, `eventType` (`PEDIDO_CREADO`, `PEDIDO_ESTADO_CAMBIADO`, `PEDIDO_ELIMINADO`), estados anterior y nuevo, total, unidades, líneas, `actor`, `occurredAt`, `schemaVersion`. **Sin el correo del cliente**: reportería y auditoría no lo necesitan. |
| Headers | `pedidos360-event-id`, `-event-type`, `-source`, `-actor`, `-schema-version`. |
| Confiabilidad | Se publica después del commit y en otro hilo; `acks=all` + idempotencia; con Kafka caído el pedido se guarda igual y el error queda en el log. |

`OrderEventStreamingTests` (4 pruebas, Kafka embebido) verifica el contrato, el orden del ciclo de vida en una
partición, la eliminación con el usuario y que una transición inválida no publique nada.
