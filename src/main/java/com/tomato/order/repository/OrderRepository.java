package com.tomato.order.repository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import com.tomato.order.entity.OrderRecord;
import com.tomato.order.entity.OrderStatus;

public interface OrderRepository extends JpaRepository<OrderRecord, Long> {
	List<OrderRecord> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
	List<OrderRecord> findByRestaurantIdOrderByCreatedAtDesc(Long restaurantId);
	java.util.Optional<OrderRecord> findByIdAndRestaurantId(Long id, Long restaurantId);
	long countByRestaurantIdAndStatusIn(Long restaurantId, Collection<OrderStatus> statuses);
	List<OrderRecord> findByRestaurantIdAndStatusInOrderByCreatedAtAsc(
			Long restaurantId, Collection<OrderStatus> statuses);
	Optional<OrderRecord> findByIdAndCustomerId(Long id, Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from OrderRecord o where o.id = :id")
	Optional<OrderRecord> lockById(@Param("id") Long id);
}
