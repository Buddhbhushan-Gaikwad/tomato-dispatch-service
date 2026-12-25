package com.tomato.restaurant;

import java.util.List;

import com.tomato.order.OrderService;
import com.tomato.order.dto.CreateOrderResponse;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.dto.OrderStatusRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ApplicationStatusResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationRequestResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.OperatingStatusRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.OperatingStatusResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ProfilePatchRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ProfileResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/restaurant/me")
@PreAuthorize("hasRole('RESTAURANT')")
@Tag(name = "Restaurant Self-Service", description = "Profile, operating status, orders, and account lifecycle for the authenticated restaurant")
@SecurityRequirement(name = "bearerAuth")
public class RestaurantSelfServiceController {
	private final RestaurantManagementService management;
	private final OrderService orders;

	public RestaurantSelfServiceController(RestaurantManagementService management, OrderService orders) {
		this.management = management;
		this.orders = orders;
	}

	@GetMapping
	@Operation(summary = "Get your restaurant profile",
			description = "Requires an active RESTAURANT bearer JWT; ownership comes from the JWT subject.")
	@ApiResponse(responseCode = "200", description = "The authenticated restaurant profile",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":7,\"name\":\"Green Garden Kitchen\",\"description\":\"Fresh vegetarian meals\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567,\"active\":true,\"acceptingOrders\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public ProfileResponse getProfile(Authentication authentication) {
		return management.getProfile(authentication);
	}

	@PatchMapping
	@Operation(summary = "Update permitted profile information",
			description = "Only name, description, address, and coordinates can be changed. Approval, account role, and owner identity are not writable.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"name\":\"Green Garden Kitchen\",\"description\":\"Fresh vegetarian meals\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567}"))))
	@ApiResponse(responseCode = "200", description = "Profile updated",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":7,\"name\":\"Green Garden Kitchen\",\"description\":\"Fresh vegetarian meals\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567,\"active\":true,\"acceptingOrders\":true}")))
	@ApiResponse(responseCode = "400", description = "Invalid profile fields or only one coordinate supplied")
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public ProfileResponse updateProfile(Authentication authentication,
			@Valid @RequestBody ProfilePatchRequest request) {
		return management.updateProfile(authentication, request);
	}

	@GetMapping("/application-status")
	@Operation(summary = "Get your application and deactivation status",
			description = "Restaurant applicants cannot log in before approval. An approved RESTAURANT account can see approval or deactivation state here.")
	@ApiResponse(responseCode = "200", description = "Current application status",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"status\":\"APPROVED\",\"active\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account has no restaurant profile")
	public ApplicationStatusResponse applicationStatus(Authentication authentication) {
		return management.applicationStatus(authentication);
	}

	@GetMapping("/operating-status")
	@Operation(summary = "Get restaurant operating status",
			description = "Admin activation is separate from the owner's temporary accepting-orders switch.")
	@ApiResponse(responseCode = "200", description = "Current activation and operating status",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"active\":true,\"acceptingOrders\":true,\"canAcceptOrders\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public OperatingStatusResponse getOperatingStatus(Authentication authentication) {
		return management.getOperatingStatus(authentication);
	}

	@PutMapping("/operating-status")
	@Operation(summary = "Open or close your restaurant for new orders",
			description = "Set acceptingOrders to false to close or true to open. Existing orders are not canceled.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"acceptingOrders\":false}"))))
	@ApiResponse(responseCode = "200", description = "Operating status changed",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"active\":true,\"acceptingOrders\":false,\"canAcceptOrders\":false}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public OperatingStatusResponse updateOperatingStatus(Authentication authentication,
			@Valid @RequestBody OperatingStatusRequest request) {
		return management.updateOperatingStatus(authentication, request.acceptingOrders());
	}

	@GetMapping("/orders")
	@Operation(summary = "List your restaurant orders",
			description = "Returns all order details for the restaurant identified by the RESTAURANT bearer JWT, newest first.")
	@ApiResponse(responseCode = "200", description = "Orders belonging to the authenticated restaurant",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "[{\"id\":105,\"status\":\"PLACED\",\"total\":249.00,\"restaurant\":{\"id\":7,\"name\":\"Green Garden Kitchen\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567},\"deliveryAddress\":\"22 Customer Street\",\"deliveryLocation\":{\"lat\":18.5,\"lng\":73.8},\"items\":[{\"menuItemId\":42,\"name\":\"Paneer Butter Masala\",\"quantity\":1,\"unitPrice\":249.00,\"subtotal\":249.00}],\"createdAt\":\"2026-12-25T01:00:00Z\"}]")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public List<OrderDetailResponse> getOrders(Authentication authentication) {
		return orders.restaurantOrders(authentication);
	}

	@GetMapping("/orders/queue")
	@Operation(summary = "Get orders requiring restaurant attention",
			description = "Returns PLACED, ACCEPTED, and READY orders in creation order.")
	@ApiResponse(responseCode = "200", description = "Restaurant order queue",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "[{\"id\":105,\"status\":\"PLACED\",\"total\":249.00,\"restaurant\":{\"id\":7,\"name\":\"Green Garden Kitchen\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567},\"deliveryAddress\":\"22 Customer Street\",\"deliveryLocation\":{\"lat\":18.5,\"lng\":73.8},\"items\":[{\"menuItemId\":42,\"name\":\"Paneer Butter Masala\",\"quantity\":1,\"unitPrice\":249.00,\"subtotal\":249.00}],\"createdAt\":\"2026-12-25T01:00:00Z\"}]")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	public List<OrderDetailResponse> getOrderQueue(Authentication authentication) {
		return orders.restaurantQueue(authentication);
	}

	@GetMapping("/orders/{orderId}")
	@Operation(summary = "Get one of your restaurant's orders",
			description = "Orders belonging to other restaurants are returned as not found.")
	@ApiResponse(responseCode = "200", description = "Order details with historical item snapshots",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":105,\"status\":\"PLACED\",\"total\":249.00,\"restaurant\":{\"id\":7,\"name\":\"Green Garden Kitchen\",\"address\":\"12 Market Road\",\"latitude\":18.5204,\"longitude\":73.8567},\"deliveryAddress\":\"22 Customer Street\",\"deliveryLocation\":{\"lat\":18.5,\"lng\":73.8},\"items\":[{\"menuItemId\":42,\"name\":\"Paneer Butter Masala\",\"quantity\":1,\"unitPrice\":249.00,\"subtotal\":249.00}],\"createdAt\":\"2026-12-25T01:00:00Z\"}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	@ApiResponse(responseCode = "404", description = "Order does not belong to this restaurant or does not exist")
	public OrderDetailResponse getOrder(Authentication authentication, @PathVariable Long orderId) {
		return orders.restaurantOrder(authentication, orderId);
	}

	@PatchMapping("/orders/{orderId}/status")
	@Operation(summary = "Advance one of your order statuses",
			description = "Uses the existing order transition rules. ACCEPTED requires successful payment, and READY writes the existing asynchronous dispatch outbox event.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"status\":\"ACCEPTED\"}"))))
	@ApiResponse(responseCode = "200", description = "Order status changed",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":105,\"status\":\"READY\",\"total\":249.00}")))
	@ApiResponse(responseCode = "400", description = "Invalid status")
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The order belongs to another restaurant")
	@ApiResponse(responseCode = "409", description = "Illegal status transition, payment missing, or pickup location missing")
	public CreateOrderResponse updateOrderStatus(Authentication authentication, @PathVariable Long orderId,
			@Valid @RequestBody OrderStatusRequest request) {
		return orders.transition(authentication, orderId, request);
	}

	@PostMapping("/deactivation-request")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@Operation(summary = "Request restaurant account deactivation",
			description = "Immediately closes the restaurant to new orders and queues an admin review. Login remains enabled until approval. Existing orders and dispatch must finish before an admin may approve.")
	@ApiResponse(responseCode = "202", description = "Deactivation request recorded for review",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":12,\"restaurantId\":7,\"status\":\"PENDING\",\"pendingOrderCount\":0,\"activeDispatchCount\":0,\"requestedAt\":\"2026-12-25T01:00:00Z\",\"loginAccess\":\"REMAINS_ENABLED_UNTIL_ADMIN_APPROVAL\"}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account is not an active restaurant")
	@ApiResponse(responseCode = "409", description = "A deactivation request is already pending")
	public DeactivationRequestResponse requestDeactivation(Authentication authentication) {
		return management.requestDeactivation(authentication);
	}
}