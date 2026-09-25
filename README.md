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

## Ejecutar en local

Requiere JDK 21. Sin perfil usa H2 en memoria (modo PostgreSQL); necesita `catalog` en el 8082.

```bash
./mvnw spring-boot:run
```

En la nube: `SPRING_PROFILES_ACTIVE=postgres` con `DB_URL`, `DB_USERNAME` y `DB_PASSWORD`
(ver `application-postgres.properties`). `CATALOG_URL` apunta al microservicio de catálogo.

## Pruebas

```bash
./mvnw test
```

`OrderControllerTests` (8), con `catalog` simulado: creación con total calculado, "no se puede
despachar sin aceptar", flujo completo hasta ENTREGADO, stock insuficiente (el pedido no cambia),
cancelación con reposición de stock, filtro por cliente, estado inválido y pedido vacío.
