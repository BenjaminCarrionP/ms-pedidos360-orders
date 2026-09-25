package cl.duoc.pedidos360.orders.repository;

import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderRepository extends JpaRepository<CustomerOrder, Long> {

    List<CustomerOrder> findAllByOrderByCreatedAtDesc();

    List<CustomerOrder> findByStatusOrderByCreatedAtDesc(OrderStatus status);

    List<CustomerOrder> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    List<CustomerOrder> findByCustomerIdAndStatusOrderByCreatedAtDesc(String customerId, OrderStatus status);
}
