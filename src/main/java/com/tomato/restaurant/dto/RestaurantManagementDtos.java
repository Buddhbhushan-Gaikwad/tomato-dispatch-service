package com.tomato.restaurant.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.tomato.restaurant.entity.DeactivationRequestStatus;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.entity.RestaurantDeactivationRequest;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class RestaurantManagementDtos {
	private RestaurantManagementDtos() {}

	public record ProfilePatchRequest(
			@Size(min = 1, max = 200) String name,
			@Size(max = 2000) String description,
			@Size(min = 1, max = 500) String address,
			@DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
			@DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude) {}

	public record ProfileResponse(Long id, String name, String description, String address,
			BigDecimal latitude, BigDecimal longitude, boolean active, boolean acceptingOrders) {
		public static ProfileResponse from(Restaurant restaurant) {
			return new ProfileResponse(restaurant.getId(), restaurant.getName(), restaurant.getDescription(),
					restaurant.getAddress(), restaurant.getLatitude(), restaurant.getLongitude(),
					restaurant.isActive(), restaurant.isAcceptingOrders());
		}
	}

	public record ApplicationStatusResponse(String status, boolean active) {}

	public record OperatingStatusRequest(@NotNull Boolean acceptingOrders) {}

	public record OperatingStatusResponse(boolean active, boolean acceptingOrders, boolean canAcceptOrders) {
		public static OperatingStatusResponse from(Restaurant restaurant) {
			return new OperatingStatusResponse(restaurant.isActive(), restaurant.isAcceptingOrders(),
					restaurant.isActive() && restaurant.isAcceptingOrders());
		}
	}

	public record DeactivationRequestResponse(Long id, Long restaurantId, DeactivationRequestStatus status,
			int pendingOrderCount, int activeDispatchCount, Instant requestedAt, String loginAccess) {
		public static DeactivationRequestResponse from(RestaurantDeactivationRequest request) {
			return new DeactivationRequestResponse(request.getId(), request.getRestaurant().getId(),
					request.getStatus(), request.getPendingOrderCount(), request.getActiveDispatchCount(),
					request.getRequestedAt(), "REMAINS_ENABLED_UNTIL_ADMIN_APPROVAL");
		}
	}

	public record DeactivationDecisionRequest(@NotNull DeactivationRequestStatus decision,
			@Size(max = 1000) String note) {}

	public record DeactivationReviewResponse(Long id, Long restaurantId, String restaurantName,
			DeactivationRequestStatus status, int pendingOrderCount, int activeDispatchCount,
			Instant requestedAt, Instant reviewedAt, String reviewNote) {
		public static DeactivationReviewResponse from(RestaurantDeactivationRequest request) {
			return new DeactivationReviewResponse(request.getId(), request.getRestaurant().getId(),
					request.getRestaurant().getName(), request.getStatus(), request.getPendingOrderCount(),
					request.getActiveDispatchCount(), request.getRequestedAt(), request.getReviewedAt(),
					request.getReviewNote());
		}
	}
}