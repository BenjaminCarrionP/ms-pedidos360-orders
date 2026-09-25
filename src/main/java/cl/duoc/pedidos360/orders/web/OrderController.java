package cl.duoc.pedidos360.orders.web;

import cl.duoc.pedidos360.orders.dto.CreateOrderRequest;
import cl.duoc.pedidos360.orders.dto.OrderResponse;
import cl.duoc.pedidos360.orders.dto.OrdersSummary;
import cl.duoc.pedidos360.orders.dto.StatusChangeRequest;
import cl.duoc.pedidos360.orders.model.OrderStatus;
import cl.duoc.pedidos360.orders.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * API interna de pedidos. Solo el BFF la consume (red privada / security group),
 * y es el BFF quien decide qué puede hacer cada rol.
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @GetMapping
    public List<OrderResponse> list(@RequestParam(required = false) String customerId,
                                    @RequestParam(required = false) OrderStatus status) {
        return service.find(customerId, status).stream().map(OrderResponse::from).toList();
    }

    @GetMapping("/summary")
    public OrdersSummary summary(@RequestParam(required = false) String customerId) {
        return service.summary(customerId);
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable Long id) {
        return OrderResponse.from(service.findById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(@Valid @RequestBody CreateOrderRequest request) {
        return OrderResponse.from(service.create(request));
    }

    @PatchMapping("/{id}/status")
    public OrderResponse changeStatus(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        return OrderResponse.from(service.changeStatus(id, request.status(), request.changedBy()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}
