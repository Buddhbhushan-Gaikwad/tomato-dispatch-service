package com.tomato.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.tomato.common.exception.ConflictException;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.dto.OrderStatusRequest;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.repository.IdempotencyRecordRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.tracking.TrackingStreamService;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.CustomerRepository;

class OrderServiceCancellationTests {
	private OrderRepository orders;
	private PaymentRepository payments;
	private TrackingStreamService trackingStreams;
	private OrderService service;
	private OrderRecord order;
	private UsernamePasswordAuthenticationToken customerAuth;
	private UsernamePasswordAuthenticationToken restaurantAuth;

	@BeforeEach
	void setUp() {
		orders = mock(OrderRepository.class);
		payments = mock(PaymentRepository.class);
		trackingStreams = mock(TrackingStreamService.class);
		RestaurantRepository restaurants = mock(RestaurantRepository.class);
		service = new OrderService(orders, mock(CustomerRepository.class),
				restaurants, mock(MenuItemRepository.class),
				mock(IdempotencyRecordRepository.class), mock(DispatchOutboxEventRepository.class),
				mock(RiderAssignmentRepository.class), mock(RiderRepository.class), payments,
				new ObjectMapper(), Clock.systemUTC(), trackingStreams,
				BigDecimal.ZERO, BigDecimal.ZERO);

		ActorIdentity customerActor = new ActorIdentity("customer@example.test");
		ActorIdentity restaurantActor = new ActorIdentity("restaurant@example.test");
		Customer customer = new Customer(customerActor);
		Restaurant restaurant = new Restaurant(restaurantActor, "Demo Kitchen", null,
				"Pickup address", new BigDecimal("18.400000"), new BigDecimal("76.560000"), true);
		when(restaurants.findByActor_Subject("restaurant@example.test")).thenReturn(Optional.of(restaurant));
		order = new OrderRecord(customer, restaurant, "Delivery address",
				new BigDecimal("18.410000"), new BigDecimal("76.570000"),
				new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO);
		when(orders.lockById(21L)).thenReturn(Optional.of(order));
		when(payments.existsByOrderIdAndStatus(21L, "SUCCEEDED")).thenReturn(false);
		customerAuth = new UsernamePasswordAuthenticationToken("customer@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
		restaurantAuth = new UsernamePasswordAuthenticationToken("restaurant@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_RESTAURANT")));
	}

	@Test
	void customerCanCancelTheirUnpaidPlacedOrder() {
		var response = service.transition(customerAuth, 21L, new OrderStatusRequest("CANCELLED"));

		assertEquals("CANCELLED", response.status());
	}

	@Test
	void rejectsCancellationAfterPaymentUntilRefundsAreSupported() {
		when(payments.existsByOrderIdAndStatus(21L, "SUCCEEDED")).thenReturn(true);

		assertThrows(ConflictException.class,
				() -> service.transition(customerAuth, 21L, new OrderStatusRequest("CANCELLED")));
		assertEquals(com.tomato.order.entity.OrderStatus.PLACED, order.getStatus());
	}

	@Test
	void restaurantCanCancelItsOwnUnpaidPlacedOrder() {
		var response = service.transition(restaurantAuth, 21L, new OrderStatusRequest("CANCELLED"));

		assertEquals("CANCELLED", response.status());
	}

	@Test
	void rejectsCancellationByAnotherCustomerOrAfterAcceptance() {
		var outsider = new UsernamePasswordAuthenticationToken("other@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
		assertThrows(AccessDeniedException.class,
				() -> service.transition(outsider, 21L, new OrderStatusRequest("CANCELLED")));

		order.setStatus(com.tomato.order.entity.OrderStatus.ACCEPTED);
		assertThrows(ConflictException.class,
				() -> service.transition(customerAuth, 21L, new OrderStatusRequest("CANCELLED")));
	}
}
