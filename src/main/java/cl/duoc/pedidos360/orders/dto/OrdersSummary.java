package cl.duoc.pedidos360.orders.dto;

import cl.duoc.pedidos360.orders.model.OrderStatus;

import java.math.BigDecimal;
import java.util.Map;

public record OrdersSummary(long totalOrders, Map<OrderStatus, Long> byStatus, BigDecimal totalAmount) {
}
