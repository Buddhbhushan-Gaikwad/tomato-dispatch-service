package com.tomato.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.tomato.common.exception.ConflictException;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.dto.CreateOrderRequest;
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

class OrderServiceMenuAvailabilityTests {
	private OrderRepository orders;
	private MenuItem item;
	private OrderService service;
	private UsernamePasswordAuthenticationToken customerAuth;

	@BeforeEach
	void setUp() {
		orders = mock(OrderRepository.class);
		CustomerRepository customers = mock(CustomerRepository.class);
		RestaurantRepository restaurants = mock(RestaurantRepository.class);
		MenuItemRepository menuItems = mock(MenuItemRepository.class);
		IdempotencyRecordRepository idempotency = mock(IdempotencyRecordRepository.class);
		Customer customer = new Customer(new ActorIdentity("customer@example.test"));
		Restaurant restaurant = mock(Restaurant.class);
		when(restaurant.getId()).thenReturn(1L);
		when(restaurant.isActive()).thenReturn(true);
		when(restaurant.getLatitude()).thenReturn(new BigDecimal("18.400000"));
		when(restaurant.getLongitude()).thenReturn(new BigDecimal("76.560000"));
		item = mock(MenuItem.class);
		when(item.getRestaurant()).thenReturn(restaurant);
		when(item.getName()).thenReturn("Paneer Butter Masala");
		when(item.getUnitPrice()).thenReturn(new BigDecimal("249.00"));
		when(item.isAvailable()).thenReturn(true);
		when(item.isDeleted()).thenReturn(false);

		when(customers.findByActor_Subject("customer@example.test")).thenReturn(Optional.of(customer));
		when(customers.lockById(null)).thenReturn(Optional.of(customer));
		when(idempotency.lockByCustomerAndKey(null, "menu-order-key")).thenReturn(Optional.empty());
		when(restaurant.isAcceptingOrders()).thenReturn(true);
		when(restaurants.lockById(1L)).thenReturn(Optional.of(restaurant));
		when(menuItems.findById(2L)).thenReturn(Optional.of(item));
		when(orders.save(any(OrderRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

		service = new OrderService(orders, customers, restaurants, menuItems, idempotency,
				mock(DispatchOutboxEventRepository.class), mock(RiderAssignmentRepository.class),
				mock(RiderRepository.class), mock(PaymentRepository.class), new ObjectMapper(), Clock.systemUTC(),
				mock(TrackingStreamService.class), BigDecimal.ZERO, BigDecimal.ZERO);
		customerAuth = new UsernamePasswordAuthenticationToken("customer@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
	}

	@Test
	void orderCreationAcceptsAnAvailableMenuItem() {
		var response = service.create(customerAuth, "menu-order-key", orderRequest());

		assertEquals("PLACED", response.status());
		assertEquals(new BigDecimal("249.00"), response.total());
	}

	@Test
	void orderCreationStillRejectsAnUnavailableMenuItem() {
		when(item.isAvailable()).thenReturn(false);

		assertThrows(ConflictException.class, () -> service.create(customerAuth, "menu-order-key", orderRequest()));
		verify(orders, never()).save(any(OrderRecord.class));
	}

	@Test
	void orderCreationRejectsADeletedMenuItem() {
		when(item.isDeleted()).thenReturn(true);

		assertThrows(ConflictException.class, () -> service.create(customerAuth, "menu-order-key", orderRequest()));
		verify(orders, never()).save(any(OrderRecord.class));
	}

	@Test
	void orderCreationRejectsAClosedRestaurant() {
		when(item.isDeleted()).thenReturn(false);
		when(item.isAvailable()).thenReturn(true);
		when(item.getRestaurant().isAcceptingOrders()).thenReturn(false);

		assertThrows(ConflictException.class, () -> service.create(customerAuth, "menu-order-key", orderRequest()));
		verify(orders, never()).save(any(OrderRecord.class));
	}

	private CreateOrderRequest orderRequest() {
		return new CreateOrderRequest(1L, "12 Test Street",
				new CreateOrderRequest.Location(new BigDecimal("18.41"), new BigDecimal("76.57")),
				List.of(new CreateOrderRequest.OrderLineRequest(2L, 1)));
	}
}