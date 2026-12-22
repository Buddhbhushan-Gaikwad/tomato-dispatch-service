package com.tomato.ai.facade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.order.OrderService;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.entity.Payment;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.entity.Rider;
import com.tomato.tracking.EtaEstimator;
import com.tomato.support.repository.ConversationRepository;
import com.tomato.user.entity.Customer;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.CustomerRepository;

class CustomerSupportFacadeTests {
	private CustomerRepository customers;
	private ConversationRepository conversations;
	private OrderService orders;
	private OrderRepository orderRecords;
	private PaymentRepository payments;
	private RiderAssignmentRepository assignments;
	private RiderLocationService locations;
	private DispatchExceptionRepository dispatchExceptions;
	private EtaEstimator etaEstimator;
	private CustomerSupportFacade facade;
	private UsernamePasswordAuthenticationToken auth;
	private OrderDetailResponse orderDetail;
	private OrderRecord orderRecord;

	@BeforeEach
	void setUp() {
		customers = mock(CustomerRepository.class);
		conversations = mock(ConversationRepository.class);
		orders = mock(OrderService.class);
		orderRecords = mock(OrderRepository.class);
		payments = mock(PaymentRepository.class);
		assignments = mock(RiderAssignmentRepository.class);
		locations = mock(RiderLocationService.class);
		dispatchExceptions = mock(DispatchExceptionRepository.class);
		etaEstimator = new EtaEstimator(25, 1.3, 3);
		var delayClassifier = new DelayReasonClassifier();
		facade = new CustomerSupportFacade(customers, conversations, orders, orderRecords,
				payments, assignments, locations, dispatchExceptions, etaEstimator, delayClassifier);
		auth = new UsernamePasswordAuthenticationToken("customer@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
		Customer customer = mock(Customer.class);
		when(customers.findByActor_Subject("customer@example.test")).thenReturn(Optional.of(customer));
		when(customer.getId()).thenReturn(7L);
		orderDetail = orderDetail("PLACED");
		orderRecord = mock(OrderRecord.class);
		when(orderRecord.getCustomer()).thenReturn(customer);
		ActorIdentity customerActor = mock(ActorIdentity.class);
		when(customer.getActor()).thenReturn(customerActor);
		when(customerActor.getSubject()).thenReturn("customer@example.test");
		when(orders.get(auth, 21L)).thenReturn(orderDetail);
		when(orderRecords.findByIdAndCustomerId(21L, 7L)).thenReturn(Optional.of(orderRecord));
		when(orderRecord.getCurrencyCode()).thenReturn("INR");
		when(payments.findFirstByOrderIdOrderByCreatedAtDesc(21L)).thenReturn(Optional.empty());
		when(assignments.findByOrderId(21L)).thenReturn(Optional.empty());
		when(dispatchExceptions.findByOrderId(21L)).thenReturn(Optional.empty());
	}

	private OrderDetailResponse orderDetail(String status) {
		return new OrderDetailResponse(21L, status, new BigDecimal("360.00"),
				new OrderDetailResponse.RestaurantSummary(7L, "Demo Kitchen", "Pickup address",
						new BigDecimal("18.400000"), new BigDecimal("76.560000")),
				"Delivery address",
				new OrderDetailResponse.DeliveryLocation(new BigDecimal("18.412000"),
						new BigDecimal("76.560000")),
				List.of(), Instant.parse("2026-12-22T10:00:00Z"));
	}

	@Test
	void providesPaymentPickupAndDeliveryContextWhenNoRiderIsAssigned() {
		var context = facade.getOrderContext(auth, 21L);

		assertEquals("UNPAID", context.payment().status());
		assertEquals(new BigDecimal("360.00"), context.payment().amount());
		assertEquals("INR", context.payment().currencyCode());
		assertEquals("Demo Kitchen", context.pickupLocation().restaurantName());
		assertEquals("Delivery address", context.deliveryLocation().address());
		assertNull(context.rider());
		assertNull(context.straightLineKmToDelivery());
		assertNull(context.etaMinutes());
		assertEquals("UNAVAILABLE_NO_ASSIGNED_RIDER", context.etaStatus());
		assertEquals("PAYMENT_NOT_CONFIRMED", context.delayClassification().reasonCode());
		verify(orders).get(auth, 21L);
	}

	@Test
	void includesFreshAssignedRiderLocationAndStraightLineDistances() {
		when(orders.get(auth, 21L)).thenReturn(orderDetail("PICKED_UP"));
		Payment payment = mock(Payment.class);
		when(payments.findFirstByOrderIdOrderByCreatedAtDesc(21L)).thenReturn(Optional.of(payment));
		when(payment.getStatus()).thenReturn("SUCCEEDED");
		when(payment.getAmount()).thenReturn(new BigDecimal("360.00"));
		when(payment.getCurrencyCode()).thenReturn("INR");
		when(payment.getUpdatedAt()).thenReturn(Instant.parse("2026-12-22T10:01:00Z"));

		var assignment = mock(com.tomato.dispatch.entity.RiderAssignment.class);
		Rider rider = mock(Rider.class);
		ActorIdentity actor = mock(ActorIdentity.class);
		when(assignments.findByOrderId(21L)).thenReturn(Optional.of(assignment));
		when(assignment.getRider()).thenReturn(rider);
		when(rider.getId()).thenReturn(12L);
		when(rider.getActor()).thenReturn(actor);
		when(actor.getDisplayName()).thenReturn("Ravi");
		when(locations.current(12L)).thenReturn(new RiderLocationService.Location(
				18.405, 76.56, Instant.parse("2026-12-22T10:02:00Z")));

		var context = facade.getOrderContext(auth, 21L);

		assertEquals("SUCCEEDED", context.payment().status());
		assertEquals("Ravi", context.rider().name());
		assertTrue(context.rider().locationAvailable());
		assertEquals(18.405, context.rider().latitude());
		assertNotNull(context.straightLineKmToPickup());
		assertNotNull(context.straightLineKmToDelivery());
		assertTrue(context.straightLineKmToPickup() > 0);
		assertTrue(context.straightLineKmToDelivery() > context.straightLineKmToPickup());
		assertFalse(context.etaStatus().isBlank());
	}

	@Test
	void doesNotLoadSupportContextWhenOrderOwnershipCheckFails() {
		when(orders.get(auth, 21L)).thenThrow(new AccessDeniedException("Forbidden"));

		assertThrows(AccessDeniedException.class, () -> facade.getOrderContext(auth, 21L));

		verifyNoInteractions(customers, orderRecords, payments, assignments, locations, dispatchExceptions);
	}
}
