package com.tomato.tracking;

import java.time.Instant;

import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.entity.OrderStatus;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.repository.RiderRepository;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {
	private final OrderRepository orders;
	private final RiderAssignmentRepository assignments;
	private final RiderRepository riders;
	private final RiderLocationService locations;
	private final DispatchExceptionRepository dispatchExceptions;
	private final EtaEstimator etaEstimator;
	private final TrackingStreamService streams;

	public TrackingController(OrderRepository orders, RiderAssignmentRepository assignments,
			RiderRepository riders, RiderLocationService locations,
			DispatchExceptionRepository dispatchExceptions, EtaEstimator etaEstimator,
			TrackingStreamService streams) {
		this.orders = orders;
		this.assignments = assignments;
		this.riders = riders;
		this.locations = locations;
		this.dispatchExceptions = dispatchExceptions;
		this.etaEstimator = etaEstimator;
		this.streams = streams;
	}

	@GetMapping("/{id}/tracking")
	@Transactional(readOnly = true)
	public TrackingResponse tracking(Authentication auth, @PathVariable Long id) {
		var order = orders.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		var assignment = assignments.findByOrderId(id);
		authorize(auth, order, assignment);
		var point = assignment.map(a -> locations.current(a.getRider().getId())).orElse(null);
		var estimate = point == null ? null : etaEstimator.estimate(order.getStatus(),
				point.latitude(), point.longitude(), order.getRestaurant().getLatitude(),
				order.getRestaurant().getLongitude(), order.getDeliveryLat(), order.getDeliveryLng());
		return response(order, assignment.map(a -> a.getRider().getId()).orElse(null),
				point, estimate);
	}

	@GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	@Transactional(readOnly = true)
	public SseEmitter track(Authentication auth, @PathVariable Long id) {
		return streams.subscribe(id, tracking(auth, id));
	}

	private TrackingResponse response(OrderRecord order, Long riderId,
			RiderLocationService.Location point, EtaEstimator.Estimate estimate) {
		String dispatchIssue = dispatchExceptions.findByOrderId(order.getId())
				.map(e -> e.getReason()).orElse(null);
		return new TrackingResponse(order.getId(), order.getStatus().name(), riderId,
				point != null, point == null ? null : point.latitude(),
				point == null ? null : point.longitude(), point == null ? null : point.lastSeen(),
				dispatchIssue,
				new PickupLocation(order.getRestaurant().getName(), order.getRestaurant().getAddress(),
						order.getRestaurant().getLatitude(), order.getRestaurant().getLongitude()),
				new DeliveryLocation(order.getDeliveryAddress(), order.getDeliveryLat(), order.getDeliveryLng()),
				estimate == null ? null : estimate.distanceToNextStopKm(),
				estimate == null ? null : estimate.estimatedRoadDistanceKm(),
				estimate == null ? null : estimate.etaMinutes(),
				estimate == null ? "UNAVAILABLE_NO_FRESH_ASSIGNED_RIDER" : estimate.basis());
	}

	private void authorize(Authentication auth, com.tomato.order.entity.OrderRecord order,
			java.util.Optional<com.tomato.dispatch.entity.RiderAssignment> assignment) {
		boolean allowed = has(auth, "ROLE_ADMIN")
				|| (has(auth, "ROLE_CUSTOMER")
					&& order.getCustomer().getActor().getSubject().equals(subject(auth)))
				|| (has(auth, "ROLE_RESTAURANT")
					&& order.getRestaurant().getActor().getSubject().equals(subject(auth)))
				|| (has(auth, "ROLE_RIDER") && assignment
					.filter(a -> a.getRider().getActor().getSubject().equals(subject(auth))).isPresent());
		if (!allowed) throw new AccessDeniedException("Forbidden");
	}

	private boolean has(Authentication auth, String authority) {
		return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
				.anyMatch(authority::equals);
	}

	private String subject(Authentication auth) {
		return auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
	}

	public record TrackingResponse(Long orderId, String status, Long riderId, boolean locationAvailable,
			Double latitude, Double longitude, Instant lastSeen, String dispatchIssue,
			PickupLocation pickupLocation, DeliveryLocation deliveryLocation,
			Double distanceToNextStopKm, Double estimatedRoadDistanceKm,
			Integer etaMinutes, String etaBasis) {}
	public record PickupLocation(String restaurantName, String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude) {}
	public record DeliveryLocation(String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude) {}
}
