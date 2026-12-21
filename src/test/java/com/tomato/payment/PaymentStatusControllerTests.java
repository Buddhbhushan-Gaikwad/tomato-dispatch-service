package com.tomato.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.entity.Payment;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.CustomerRepository;

class PaymentStatusControllerTests {
	private CustomerRepository customers;
	private OrderRepository orders;
	private PaymentRepository payments;
	private PaymentStatusController controller;
	private Customer customer;
	private OrderRecord order;
	private UsernamePasswordAuthenticationToken auth;

	@BeforeEach
	void setUp() {
		customers = mock(CustomerRepository.class);
		orders = mock(OrderRepository.class);
		payments = mock(PaymentRepository.class);
		controller = new PaymentStatusController(customers, orders, payments);
		customer = mock(Customer.class);
		order = mock(OrderRecord.class);
		auth = new UsernamePasswordAuthenticationToken("customer-subject", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
		when(customers.findByActor_Subject("customer-subject")).thenReturn(Optional.of(customer));
		when(customer.getId()).thenReturn(7L);
		when(orders.findByIdAndCustomerId(9L, 7L)).thenReturn(Optional.of(order));
		when(order.getTotal()).thenReturn(new BigDecimal("25.50"));
		when(order.getCurrencyCode()).thenReturn("INR");
	}

	@Test
	void returnsUnpaidForAnOwnedOrderWithoutPayment() {
		when(payments.findFirstByOrderIdOrderByCreatedAtDesc(9L)).thenReturn(Optional.empty());

		var result = controller.status(auth, 9L);

		assertEquals("UNPAID", result.status());
		assertEquals(new BigDecimal("25.50"), result.amount());
		assertEquals("INR", result.currencyCode());
		assertNull(result.updatedAt());
	}

	@Test
	void returnsTheLatestPaymentStatusForAnOwnedOrder() {
		Payment payment = mock(Payment.class);
		Instant updatedAt = Instant.parse("2026-01-02T03:04:05Z");
		when(payments.findFirstByOrderIdOrderByCreatedAtDesc(9L)).thenReturn(Optional.of(payment));
		when(payment.getStatus()).thenReturn("SUCCEEDED");
		when(payment.getAmount()).thenReturn(new BigDecimal("25.50"));
		when(payment.getCurrencyCode()).thenReturn("INR");
		when(payment.getUpdatedAt()).thenReturn(updatedAt);

		var result = controller.status(auth, 9L);

		assertEquals("SUCCEEDED", result.status());
		assertEquals(updatedAt, result.updatedAt());
	}

	@Test
	void doesNotReturnPaymentStatusForAnotherCustomersOrder() {
		when(orders.findByIdAndCustomerId(9L, 7L)).thenReturn(Optional.empty());

		assertThrows(ApiNotFoundException.class, () -> controller.status(auth, 9L));
	}
}
