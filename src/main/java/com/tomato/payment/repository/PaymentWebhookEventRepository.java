package com.tomato.payment.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.payment.entity.PaymentWebhookEvent;

public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, String> {
	Optional<PaymentWebhookEvent> findByEventId(String eventId);
	long deleteByOrderId(Long orderId);
}
