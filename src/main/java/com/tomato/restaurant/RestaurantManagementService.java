package com.tomato.restaurant;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.admin.AdminAuditService;
import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.common.exception.ConflictException;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ApplicationStatusResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationDecisionRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationRequestResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.DeactivationReviewResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.OperatingStatusResponse;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ProfilePatchRequest;
import com.tomato.restaurant.dto.RestaurantManagementDtos.ProfileResponse;
import com.tomato.restaurant.entity.DeactivationRequestStatus;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.entity.RestaurantDeactivationRequest;
import com.tomato.restaurant.repository.RestaurantDeactivationRequestRepository;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;

@Service
public class RestaurantManagementService {
	private static final List<OrderStatus> PENDING_ORDER_STATUSES = List.of(OrderStatus.PLACED, OrderStatus.ACCEPTED);
	private static final List<OrderStatus> ACTIVE_DISPATCH_STATUSES = List.of(OrderStatus.READY, OrderStatus.PICKED_UP);

	private final RestaurantOwnershipService ownership;
	private final RestaurantRepository restaurants;
	private final RestaurantDeactivationRequestRepository deactivationRequests;
	private final OrderRepository orders;
	private final AccountCredentialRepository credentials;
	private final ActorIdentityRepository actors;
	private final AdminAuditService audit;

	public RestaurantManagementService(RestaurantOwnershipService ownership, RestaurantRepository restaurants,
			RestaurantDeactivationRequestRepository deactivationRequests, OrderRepository orders,
			AccountCredentialRepository credentials, ActorIdentityRepository actors, AdminAuditService audit) {
		this.ownership = ownership;
		this.restaurants = restaurants;
		this.deactivationRequests = deactivationRequests;
		this.orders = orders;
		this.credentials = credentials;
		this.actors = actors;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public ProfileResponse getProfile(Authentication authentication) {
		return ProfileResponse.from(ownership.requireActiveRestaurant(authentication));
	}

	@Transactional
	public ProfileResponse updateProfile(Authentication authentication, ProfilePatchRequest request) {
		if (request.name() != null && request.name().isBlank()) {
			throw new IllegalArgumentException("Restaurant name cannot be blank");
		}
		if (request.address() != null && request.address().isBlank()) {
			throw new IllegalArgumentException("Restaurant address cannot be blank");
		}
		if ((request.latitude() == null) != (request.longitude() == null)) {
			throw new IllegalArgumentException("Latitude and longitude must be updated together");
		}
		Restaurant restaurant = ownership.lockActiveRestaurant(authentication);
		restaurant.updateProfile(request.name(), request.description(), request.address(),
				request.latitude(), request.longitude());
		return ProfileResponse.from(restaurant);
	}

	@Transactional(readOnly = true)
	public ApplicationStatusResponse applicationStatus(Authentication authentication) {
		Restaurant restaurant = ownership.requireRestaurant(authentication);
		String status = deactivationRequests.findFirstByRestaurantIdAndStatusOrderByRequestedAtDesc(
				restaurant.getId(), DeactivationRequestStatus.PENDING).isPresent()
					? "DEACTIVATION_PENDING" : restaurant.isActive() ? "APPROVED" : "DEACTIVATED";
		return new ApplicationStatusResponse(status, restaurant.isActive());
	}

	@Transactional(readOnly = true)
	public OperatingStatusResponse getOperatingStatus(Authentication authentication) {
		return OperatingStatusResponse.from(ownership.requireActiveRestaurant(authentication));
	}

	@Transactional
	public OperatingStatusResponse updateOperatingStatus(Authentication authentication, boolean acceptingOrders) {
		Restaurant restaurant = ownership.lockActiveRestaurant(authentication);
		if (acceptingOrders && deactivationRequests.findFirstByRestaurantIdAndStatusOrderByRequestedAtDesc(
				restaurant.getId(), DeactivationRequestStatus.PENDING).isPresent()) {
			throw new ConflictException("Restaurant cannot reopen while deactivation review is pending");
		}
		restaurant.setAcceptingOrders(acceptingOrders);
		return OperatingStatusResponse.from(restaurant);
	}

	@Transactional
	public DeactivationRequestResponse requestDeactivation(Authentication authentication) {
		Restaurant restaurant = ownership.lockActiveRestaurant(authentication);
		if (deactivationRequests.findFirstByRestaurantIdAndStatusOrderByRequestedAtDesc(
				restaurant.getId(), DeactivationRequestStatus.PENDING).isPresent()) {
			throw new ConflictException("A deactivation request is already pending");
		}
		int pendingOrderCount = (int) orders.countByRestaurantIdAndStatusIn(
				restaurant.getId(), PENDING_ORDER_STATUSES);
		int activeDispatchCount = (int) orders.countByRestaurantIdAndStatusIn(
				restaurant.getId(), ACTIVE_DISPATCH_STATUSES);
		boolean acceptingOrdersBefore = restaurant.isAcceptingOrders();
		restaurant.setAcceptingOrders(false);
		RestaurantDeactivationRequest request = deactivationRequests.save(new RestaurantDeactivationRequest(
				restaurant, restaurant.getActor(), acceptingOrdersBefore, pendingOrderCount, activeDispatchCount));
		audit.record(authentication, "RESTAURANT_DEACTIVATION_REQUESTED", "RESTAURANT",
			restaurant.getId().toString(), Map.of("pendingOrderCount", pendingOrderCount,
					"activeDispatchCount", activeDispatchCount));
		return DeactivationRequestResponse.from(request);
	}

	@Transactional(readOnly = true)
	public List<DeactivationReviewResponse> pendingDeactivationRequests() {
		return deactivationRequests.findByStatusOrderByRequestedAtAsc(DeactivationRequestStatus.PENDING)
				.stream().map(DeactivationReviewResponse::from).toList();
	}

	@Transactional
	public DeactivationReviewResponse reviewDeactivationRequest(Authentication authentication, Long requestId,
			DeactivationDecisionRequest decision) {
		RestaurantDeactivationRequest request = deactivationRequests.lockById(requestId)
				.orElseThrow(() -> new ApiNotFoundException("Deactivation request not found"));
		if (request.getStatus() != DeactivationRequestStatus.PENDING) {
			throw new ConflictException("Deactivation request has already been reviewed");
		}
		if (decision.decision() == DeactivationRequestStatus.PENDING) {
			throw new IllegalArgumentException("Decision must be APPROVED or REJECTED");
		}
		Restaurant restaurant = restaurants.lockById(request.getRestaurant().getId())
				.orElseThrow(() -> new ApiNotFoundException("Restaurant not found"));
		var reviewer = actors.findBySubject(ownership.subject(authentication))
				.orElseThrow(() -> new ApiNotFoundException("Admin actor not found"));

		if (decision.decision() == DeactivationRequestStatus.APPROVED) {
			int pendingOrderCount = (int) orders.countByRestaurantIdAndStatusIn(
					restaurant.getId(), PENDING_ORDER_STATUSES);
			int activeDispatchCount = (int) orders.countByRestaurantIdAndStatusIn(
					restaurant.getId(), ACTIVE_DISPATCH_STATUSES);
			if (pendingOrderCount > 0 || activeDispatchCount > 0) {
				throw new ConflictException("Cannot deactivate while orders or dispatch operations are still active");
			}
			var credential = credentials.findById(restaurant.getId())
					.orElseThrow(() -> new ApiNotFoundException("Restaurant credentials not found"));
			restaurant.setAcceptingOrders(false);
			restaurant.setActive(false);
			credential.setEnabled(false);
		} else if (restaurant.isActive()) {
			restaurant.setAcceptingOrders(request.wasAcceptingOrders());
		}

		request.review(decision.decision(), reviewer, decision.note());
		audit.record(authentication, "RESTAURANT_DEACTIVATION_" + decision.decision(), "RESTAURANT",
			restaurant.getId().toString(), Map.of("requestId", requestId));
		return DeactivationReviewResponse.from(request);
	}
}