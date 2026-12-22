package com.tomato.order;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.CreateOrderResponse;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.dto.OrderStatusRequest;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
	private final OrderService orderService;

	public OrderController(OrderService orderService) {
		this.orderService = orderService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasRole('CUSTOMER')")
	public CreateOrderResponse create(Authentication authentication,
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody CreateOrderRequest request) {
		return orderService.create(authentication, idempotencyKey, request);
	}

	@PostMapping("/{id}/status")
	@PreAuthorize("hasAnyRole('CUSTOMER','RESTAURANT','RIDER')")
	public CreateOrderResponse status(Authentication authentication, @PathVariable Long id,
			@Valid @RequestBody OrderStatusRequest request) {
		return orderService.transition(authentication, id, request);
	}

	@GetMapping("/{id}")
	public OrderDetailResponse get(Authentication authentication, @PathVariable Long id) {
		return orderService.get(authentication, id);
	}

	@GetMapping("/restaurant/queue")
	@PreAuthorize("hasRole('RESTAURANT')")
	public List<OrderDetailResponse> restaurantQueue(Authentication authentication) {
		return orderService.restaurantQueue(authentication);
	}
}
