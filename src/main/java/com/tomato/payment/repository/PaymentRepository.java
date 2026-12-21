package com.tomato.payment.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.payment.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
	boolean existsByOrderIdAndStatus(Long orderId, String status);
	java.util.Optional<Payment> findFirstByOrderIdOrderByCreatedAtDesc(Long orderId);
	long deleteByOrderId(Long orderId);
}
