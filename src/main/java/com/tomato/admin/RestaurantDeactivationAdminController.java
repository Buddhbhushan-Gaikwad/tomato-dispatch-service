package com.tomato.admin;

import java.util.List;

import com.tomato.restaurant.RestaurantManagementService;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationDecisionRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationReviewResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/restaurant-deactivation-requests")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Restaurant Deactivation Review", description = "Admin review of restaurant account deactivation requests")
@SecurityRequirement(name = "bearerAuth")
public class RestaurantDeactivationAdminController {
	private final RestaurantManagementService management;

	public RestaurantDeactivationAdminController(RestaurantManagementService management) {
		this.management = management;
	}

	@GetMapping
	@Operation(summary = "List pending restaurant deactivation requests")
	@ApiResponse(responseCode = "200", description = "Pending requests for administrative review",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "[{\"id\":12,\"restaurantId\":7,\"restaurantName\":\"Green Garden Kitchen\",\"status\":\"PENDING\",\"pendingOrderCount\":0,\"activeDispatchCount\":0,\"requestedAt\":\"2026-12-25T01:00:00Z\",\"reviewedAt\":null,\"reviewNote\":null}]")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "ADMIN role required")
	public List<DeactivationReviewResponse> listPending() {
		return management.pendingDeactivationRequests();
	}

	@PatchMapping("/{requestId}")
	@Operation(summary = "Approve or reject a deactivation request",
			description = "Approval is rejected while any PLACED, ACCEPTED, READY, or PICKED_UP orders remain.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"decision\":\"APPROVED\",\"note\":\"Open orders are complete\"}"))))
	@ApiResponse(responseCode = "200", description = "Request reviewed",
			content = @Content(mediaType = "application/json", examples = @ExampleObject(
					value = "{\"id\":12,\"restaurantId\":7,\"restaurantName\":\"Green Garden Kitchen\",\"status\":\"APPROVED\",\"pendingOrderCount\":0,\"activeDispatchCount\":0,\"requestedAt\":\"2026-12-25T01:00:00Z\",\"reviewedAt\":\"2026-12-25T01:05:00Z\",\"reviewNote\":\"Orders completed\"}")))
	@ApiResponse(responseCode = "400", description = "Invalid decision")
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "ADMIN role required")
	@ApiResponse(responseCode = "404", description = "Request not found")
	@ApiResponse(responseCode = "409", description = "Request is not pending or active orders/dispatch prevent approval")
	public DeactivationReviewResponse review(Authentication authentication, @PathVariable Long requestId,
			@Valid @RequestBody DeactivationDecisionRequest request) {
		return management.reviewDeactivationRequest(authentication, requestId, request);
	}
}