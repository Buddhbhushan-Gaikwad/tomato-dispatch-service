package com.tomato.payment;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.user.repository.CustomerRepository;

@RestController
@RequestMapping("/api/payments")
public class PaymentStatusController {
	private final CustomerRepository customers;
	private final OrderRepository orders;
	private final PaymentRepository payments;

	public PaymentStatusController(CustomerRepository customers, OrderRepository orders,
			PaymentRepository payments) {
		this.customers = customers;
		this.orders = orders;
		this.payments = payments;
	}

	@GetMapping("/orders/{orderId}")
	@PreAuthorize("hasRole('CUSTOMER')")
	@Transactional(readOnly = true)
	public PaymentStatusResponse status(Authentication auth, @PathVariable Long orderId) {
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		var customer = customers.findByActor_Subject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
		var order = orders.findByIdAndCustomerId(orderId, customer.getId())
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		return payments.findFirstByOrderIdOrderByCreatedAtDesc(orderId)
				.map(payment -> new PaymentStatusResponse(orderId, payment.getStatus(),
						payment.getAmount(), payment.getCurrencyCode(), payment.getUpdatedAt()))
				.orElseGet(() -> new PaymentStatusResponse(orderId, "UNPAID",
						order.getTotal(), order.getCurrencyCode(), null));
	}

	public record PaymentStatusResponse(Long orderId, String status, BigDecimal amount,
			String currencyCode, Instant updatedAt) {}
}
