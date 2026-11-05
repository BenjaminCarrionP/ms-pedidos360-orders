package cl.duoc.pedidos360.orders.repository;

import cl.duoc.pedidos360.orders.model.CustomerOrder;
import cl.duoc.pedidos360.orders.model.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<CustomerOrder, Long> {

    /**
     * Lee el pedido bloqueando su fila (SELECT ... FOR UPDATE) hasta que termine la transacción. Si dos
     * operaciones intentan cambiar el mismo pedido a la vez, la segunda espera a que la primera confirme y
     * entonces ve el estado nuevo (por ejemplo, ya ACEPTADO), así que no puede repetir la transición.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> findByIdForUpdate(@Param("id") Long id);

    List<CustomerOrder> findAllByOrderByCreatedAtDesc();

    List<CustomerOrder> findByStatusOrderByCreatedAtDesc(OrderStatus status);

    List<CustomerOrder> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    List<CustomerOrder> findByCustomerIdAndStatusOrderByCreatedAtDesc(String customerId, OrderStatus status);
}
