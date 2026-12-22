package com.tomato.dispatch.repository;

import java.util.Optional;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.tomato.dispatch.entity.RiderAssignment;
import com.tomato.order.entity.OrderStatus;

public interface RiderAssignmentRepository extends JpaRepository<RiderAssignment, Long> {
	Optional<RiderAssignment> findByOrderId(Long orderId);
	Optional<RiderAssignment> findByOrderIdAndRiderId(Long orderId, Long riderId);
	List<RiderAssignment> findByRiderId(Long riderId);
	@Query("select a from RiderAssignment a where a.order.status = :status")
	List<RiderAssignment> findByOrderStatus(OrderStatus status);
	long deleteByOrderId(Long orderId);
}
