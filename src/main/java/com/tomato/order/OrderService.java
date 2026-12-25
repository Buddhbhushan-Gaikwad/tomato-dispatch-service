package com.tomato.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.common.exception.ConflictException;
import com.tomato.dispatch.entity.DispatchOutboxEvent;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.CreateOrderResponse;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.dto.OrderStatusRequest;
import com.tomato.order.entity.IdempotencyRecord;
import com.tomato.order.entity.OrderItem;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.IdempotencyRecordRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.tracking.TrackingStreamService;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.CustomerRepository;

@Service
public class OrderService {
	private static final int MAX_QUANTITY_PER_ITEM = 50;

	private final OrderRepository orders;
	private final CustomerRepository customers;
	private final RestaurantRepository restaurants;
	private final MenuItemRepository menuItems;
	private final IdempotencyRecordRepository idempotency;
	private final DispatchOutboxEventRepository outbox;
	private final RiderAssignmentRepository assignments;
	private final RiderRepository riders;
	private final PaymentRepository payments;
	private final ObjectMapper objectMapper;
	private final BigDecimal deliveryFee;
	private final BigDecimal taxRate;
	private final Clock clock;
	private final TrackingStreamService trackingStreams;

	public OrderService(OrderRepository orders, CustomerRepository customers,
			RestaurantRepository restaurants, MenuItemRepository menuItems,
			IdempotencyRecordRepository idempotency, DispatchOutboxEventRepository outbox,
			RiderAssignmentRepository assignments, RiderRepository riders, PaymentRepository payments,
			ObjectMapper objectMapper,
			Clock clock,
			TrackingStreamService trackingStreams,
			@Value("${tomato.pricing.delivery-fee:0.00}") BigDecimal deliveryFee,
			@Value("${tomato.pricing.tax-rate:0.00}") BigDecimal taxRate) {
		this.orders = orders;
		this.customers = customers;
		this.restaurants = restaurants;
		this.menuItems = menuItems;
		this.idempotency = idempotency;
		this.outbox = outbox;
		this.assignments = assignments;
		this.riders = riders;
		this.payments = payments;
		this.objectMapper = objectMapper;
		this.clock = clock;
		this.trackingStreams = trackingStreams;
		this.deliveryFee = deliveryFee.setScale(2, RoundingMode.HALF_UP);
		this.taxRate = taxRate;
		if (deliveryFee.signum() < 0 || taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.ONE) > 0) {
			throw new IllegalArgumentException("Invalid local pricing configuration");
		}
	}

	@Transactional
	public CreateOrderResponse create(Authentication auth, String idempotencyKey,
			CreateOrderRequest request) {
		if (!hasAuthority(auth, "ROLE_CUSTOMER")) throw new AccessDeniedException("Customer role required");
		if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 200) {
			throw new IllegalArgumentException("Idempotency-Key must contain 1 to 200 characters");
		}
		Customer found = customers.findByActor_Subject(subject(auth))
				.orElseThrow(() -> new ApiNotFoundException("Authenticated customer actor not found"));
		Customer customer = customers.lockById(found.getId())
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
		byte[] requestHash = hash(request);
		var existing = idempotency.lockByCustomerAndKey(customer.getId(), idempotencyKey);
		if (existing.isPresent()) {
			IdempotencyRecord record = existing.get();
			if (!Arrays.equals(record.getRequestSha256(), requestHash)) {
				throw new ConflictException("Idempotency key reused with a different request");
			}
			try {
				return objectMapper.readValue(record.getResponseSnapshot(), CreateOrderResponse.class);
			} catch (Exception e) {
				throw new IllegalStateException("Stored idempotency response is invalid");
			}
		}

		validateCoordinates(request);
		Restaurant restaurant = restaurants.lockById(request.restaurantId())
				.filter(Restaurant::isActive)
				.orElseThrow(() -> new ApiNotFoundException("Active restaurant not found"));
		if (!restaurant.isAcceptingOrders()) {
			throw new ConflictException("Restaurant is temporarily closed to new orders");
		}
		if (restaurant.getLatitude() == null || restaurant.getLongitude() == null) {
			throw new ConflictException("Restaurant pickup coordinates are not configured");
		}

		Map<Long, Integer> quantities = new TreeMap<>();
		for (var line : request.items()) {
			if (line.quantity() <= 0 || line.quantity() > MAX_QUANTITY_PER_ITEM) {
				throw new IllegalArgumentException("Each item quantity must be between 1 and 50");
			}
			quantities.merge(line.menuItemId(), line.quantity(), Integer::sum);
		}
		if (quantities.isEmpty()) throw new IllegalArgumentException("At least one menu item is required");

		Map<MenuItem, Integer> selectedItems = new java.util.LinkedHashMap<>();
		BigDecimal subtotal = BigDecimal.ZERO;
		for (var entry : quantities.entrySet()) {
			if (entry.getValue() > MAX_QUANTITY_PER_ITEM) {
				throw new IllegalArgumentException("Combined quantity for an item cannot exceed 50");
			}
			MenuItem item = menuItems.findById(entry.getKey())
					.orElseThrow(() -> new ApiNotFoundException("Menu item not found"));
			if (item.isDeleted() || !item.isAvailable()
					|| !item.getRestaurant().getId().equals(restaurant.getId())) {
				throw new ConflictException("Menu item is unavailable or belongs to another restaurant");
			}
			selectedItems.put(item, entry.getValue());
			subtotal = subtotal.add(item.getUnitPrice().multiply(BigDecimal.valueOf(entry.getValue())));
		}
		subtotal = subtotal.setScale(2, RoundingMode.HALF_UP);
		BigDecimal tax = subtotal.multiply(taxRate).setScale(2, RoundingMode.HALF_UP);
		OrderRecord order = new OrderRecord(customer, restaurant, request.deliveryAddress().trim(),
				request.deliveryLocation().lat(), request.deliveryLocation().lng(),
				subtotal, deliveryFee, tax);
		for (var selected : selectedItems.entrySet()) {
			order.getItems().add(new OrderItem(order, selected.getKey(), selected.getValue()));
		}
		order = orders.save(order);
		CreateOrderResponse response = response(order);
		try {
			String snapshot = objectMapper.writeValueAsString(response);
			idempotency.save(new IdempotencyRecord(customer, idempotencyKey, requestHash, order, snapshot));
		} catch (Exception e) {
			throw new IllegalStateException("Could not save order idempotency record");
		}
		return response;
	}

	@Transactional
	public CreateOrderResponse transition(Authentication auth, Long id, OrderStatusRequest request) {
		OrderRecord order = orders.lockById(id)
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		OrderStatus target;
		try {
			target = OrderStatus.valueOf(request.status());
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("Invalid order status");
		}

		boolean restaurant = hasAuthority(auth, "ROLE_RESTAURANT");
		boolean rider = hasAuthority(auth, "ROLE_RIDER");
		Restaurant ownRestaurant = null;
		if (restaurant) {
			ownRestaurant = restaurants.findByActor_Subject(subject(auth))
					.filter(Restaurant::isActive)
					.orElseThrow(() -> new AccessDeniedException("Active restaurant account required"));
			if (!Objects.equals(ownRestaurant.getId(), order.getRestaurant().getId())) {
				throw new AccessDeniedException("Restaurant can only update its own orders");
			}
		}
		if (target == OrderStatus.CANCELLED) {
			cancel(auth, id, order, restaurant);
			trackingStreams.publishStatusAfterCommit(id, target.name());
			return response(order);
		}
		Long riderId = null;
		if (rider) {
			riderId = riders.findByActor_Subject(subject(auth))
					.map(com.tomato.rider.entity.Rider::getId)
					.orElseThrow(() -> new AccessDeniedException("Rider account not found"));
			if (assignments.findByOrderIdAndRiderId(id, riderId).isEmpty()) {
				throw new AccessDeniedException("Rider is not assigned to this order");
			}
		}
		if (!restaurant && !rider) throw new AccessDeniedException("Restaurant or assigned rider role required");

		if (restaurant && target == OrderStatus.ACCEPTED
				&& !payments.existsByOrderIdAndStatus(id, "SUCCEEDED")) {
			throw new ConflictException("Payment must succeed before restaurant acceptance");
		}
		OrderStatus expected = switch (order.getStatus()) {
			case PLACED -> restaurant ? OrderStatus.ACCEPTED : null;
			case ACCEPTED -> restaurant ? OrderStatus.READY : null;
			case READY -> rider ? OrderStatus.PICKED_UP : null;
			case PICKED_UP -> rider ? OrderStatus.DELIVERED : null;
			case DELIVERED, CANCELLED -> null;
		};
		if (expected == null || target != expected) {
			throw new ConflictException("Illegal order status transition");
		}
		if (target == OrderStatus.READY
				&& (order.getRestaurant().getLatitude() == null
						|| order.getRestaurant().getLongitude() == null)) {
			throw new ConflictException("Restaurant pickup coordinates are not configured");
		}
		order.setStatus(target);
		if (target == OrderStatus.READY) outbox.save(new DispatchOutboxEvent(order, clock.instant()));
		if (target == OrderStatus.DELIVERED) {
			com.tomato.rider.entity.Rider assignedRider = riders.findById(riderId)
					.orElseThrow(() -> new AccessDeniedException("Rider account not found"));
			assignedRider.setActiveAssignmentCount(
					Math.max(0, assignedRider.getActiveAssignmentCount() - 1));
		}
		trackingStreams.publishStatusAfterCommit(id, target.name());
		return response(order);
	}

	private void cancel(Authentication auth, Long id, OrderRecord order, boolean restaurant) {
		boolean customer = hasAuthority(auth, "ROLE_CUSTOMER");
		boolean customerOwnsOrder = customer
				&& order.getCustomer().getActor().getSubject().equals(subject(auth));
		boolean restaurantOwnsOrder = restaurant
				&& order.getRestaurant().getActor().getSubject().equals(subject(auth));
		if (!customerOwnsOrder && !restaurantOwnsOrder) {
			throw new AccessDeniedException("Only the customer or restaurant for this order can cancel it");
		}
		if (order.getStatus() != OrderStatus.PLACED) {
			throw new ConflictException("Only placed orders can be cancelled");
		}
		if (payments.existsByOrderIdAndStatus(id, "SUCCEEDED")) {
			throw new ConflictException("Paid orders cannot be cancelled until refunds are supported");
		}
		order.setStatus(OrderStatus.CANCELLED);
	}

	@Transactional(readOnly = true)
	public OrderDetailResponse get(Authentication auth, Long id) {
		OrderRecord order = orders.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		boolean restaurantOwnsOrder = hasAuthority(auth, "ROLE_RESTAURANT")
				&& restaurants.findByActor_Subject(subject(auth)).filter(Restaurant::isActive)
						.map(restaurant -> restaurant.getId().equals(order.getRestaurant().getId())).orElse(false);
		boolean authorized = hasAuthority(auth, "ROLE_ADMIN")
				|| (hasAuthority(auth, "ROLE_CUSTOMER")
					&& order.getCustomer().getActor().getSubject().equals(subject(auth)))
				|| restaurantOwnsOrder
				|| (hasAuthority(auth, "ROLE_RIDER")
					&& riders.findByActor_Subject(subject(auth))
							.map(com.tomato.rider.entity.Rider::getId)
							.flatMap(riderId -> assignments.findByOrderIdAndRiderId(id, riderId))
							.isPresent());
		if (!authorized) throw new AccessDeniedException("Forbidden");
		return detail(order);
	}

	@Transactional(readOnly = true)
	public List<OrderDetailResponse> restaurantQueue(Authentication auth) {
		if (!hasAuthority(auth, "ROLE_RESTAURANT")) {
			throw new AccessDeniedException("Restaurant role required");
		}
		Restaurant restaurant = restaurants.findByActor_Subject(subject(auth)).filter(Restaurant::isActive)
				.orElseThrow(() -> new ApiNotFoundException("Authenticated restaurant actor not found"));
		return orders.findByRestaurantIdAndStatusInOrderByCreatedAtAsc(restaurant.getId(),
				List.of(OrderStatus.PLACED, OrderStatus.ACCEPTED, OrderStatus.READY))
				.stream().map(this::detail).toList();
	}

	@Transactional(readOnly = true)
	public List<OrderDetailResponse> restaurantOrders(Authentication auth) {
		Restaurant restaurant = activeRestaurant(auth);
		return orders.findByRestaurantIdOrderByCreatedAtDesc(restaurant.getId()).stream()
				.map(this::detail).toList();
	}

	@Transactional(readOnly = true)
	public OrderDetailResponse restaurantOrder(Authentication auth, Long id) {
		Restaurant restaurant = activeRestaurant(auth);
		OrderRecord order = orders.findByIdAndRestaurantId(id, restaurant.getId())
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		return detail(order);
	}

	private Restaurant activeRestaurant(Authentication auth) {
		if (!hasAuthority(auth, "ROLE_RESTAURANT")) {
			throw new AccessDeniedException("Restaurant role required");
		}
		return restaurants.findByActor_Subject(subject(auth)).filter(Restaurant::isActive)
				.orElseThrow(() -> new AccessDeniedException("Active restaurant account required"));
	}

	private void validateCoordinates(CreateOrderRequest request) {
		if (request.deliveryLocation().lat().compareTo(new BigDecimal("-90")) < 0
				|| request.deliveryLocation().lat().compareTo(new BigDecimal("90")) > 0
				|| request.deliveryLocation().lng().compareTo(new BigDecimal("-180")) < 0
				|| request.deliveryLocation().lng().compareTo(new BigDecimal("180")) > 0) {
			throw new IllegalArgumentException("Delivery location is outside valid coordinate bounds");
		}
	}

	private byte[] hash(CreateOrderRequest request) {
		try {
			Map<Long, Integer> quantities = new TreeMap<>();
			for (var item : request.items()) quantities.merge(item.menuItemId(), item.quantity(), Integer::sum);
			String canonical = request.restaurantId() + "\n"
					+ request.deliveryAddress().trim() + "\n"
					+ request.deliveryLocation().lat().stripTrailingZeros().toPlainString() + "\n"
					+ request.deliveryLocation().lng().stripTrailingZeros().toPlainString() + "\n"
					+ quantities;
			return MessageDigest.getInstance("SHA-256")
					.digest(canonical.getBytes(StandardCharsets.UTF_8));
		} catch (Exception e) {
			throw new IllegalStateException("Could not hash order request");
		}
	}

	private String subject(Authentication auth) {
		return auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
	}

	private boolean hasAuthority(Authentication auth, String authority) {
		return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
				.anyMatch(authority::equals);
	}

	private CreateOrderResponse response(OrderRecord order) {
		return new CreateOrderResponse(order.getId(), order.getStatus().name(), order.getTotal());
	}

	private OrderDetailResponse detail(OrderRecord order) {
		var items = order.getItems().stream().map(item -> new OrderDetailResponse.ItemSummary(
				item.getMenuItem().getId(), item.getItemNameSnapshot(), item.getQuantity(),
				item.getUnitPriceSnapshot(), item.getLineSubtotal())).toList();
		return new OrderDetailResponse(order.getId(), order.getStatus().name(), order.getTotal(),
				new OrderDetailResponse.RestaurantSummary(order.getRestaurant().getId(),
						order.getRestaurant().getName(), order.getRestaurant().getAddress(),
						order.getRestaurant().getLatitude(), order.getRestaurant().getLongitude()),
				order.getDeliveryAddress(),
				new OrderDetailResponse.DeliveryLocation(order.getDeliveryLat(), order.getDeliveryLng()),
				items, order.getCreatedAt());
	}
}
