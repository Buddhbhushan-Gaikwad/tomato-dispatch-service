package com.tomato.tracking;

import java.time.Instant;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.repository.RiderRepository;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {
	private final OrderRepository orders;
	private final RiderAssignmentRepository assignments;
	private final RiderRepository riders;
	private final RiderLocationService locations;
	private final DispatchExceptionRepository dispatchExceptions;

	public TrackingController(OrderRepository orders, RiderAssignmentRepository assignments,
			RiderRepository riders, RiderLocationService locations,
			DispatchExceptionRepository dispatchExceptions) {
		this.orders = orders;
		this.assignments = assignments;
		this.riders = riders;
		this.locations = locations;
		this.dispatchExceptions = dispatchExceptions;
	}

	@GetMapping("/{id}/tracking")
	@Transactional(readOnly = true)
	public TrackingResponse tracking(Authentication auth, @PathVariable Long id) {
		var order = orders.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		var assignment = assignments.findByOrderId(id);
		boolean allowed = has(auth, "ROLE_ADMIN")
				|| (has(auth, "ROLE_CUSTOMER")
					&& order.getCustomer().getActor().getSubject().equals(subject(auth)))
				|| (has(auth, "ROLE_RESTAURANT")
					&& order.getRestaurant().getActor().getSubject().equals(subject(auth)))
				|| (has(auth, "ROLE_RIDER") && assignment
					.filter(a -> a.getRider().getActor().getSubject().equals(subject(auth))).isPresent());
		if (!allowed) throw new AccessDeniedException("Forbidden");

		if (assignment.isEmpty()) {
			return new TrackingResponse(id, order.getStatus().name(), null,
					false, null, null, null,
					dispatchExceptions.findByOrderId(id).map(e -> e.getReason()).orElse(null));
		}
		var rider = assignment.get().getRider();
		RiderLocationService.Location point = locations.current(rider.getId());
		return new TrackingResponse(id, order.getStatus().name(), rider.getId(),
				point != null,
				point == null ? null : point.latitude(),
				point == null ? null : point.longitude(),
				point == null ? null : point.lastSeen(),
				dispatchExceptions.findByOrderId(id).map(e -> e.getReason()).orElse(null));
	}

	private boolean has(Authentication auth, String authority) {
		return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
				.anyMatch(authority::equals);
	}

	private String subject(Authentication auth) {
		return auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
	}

	public record TrackingResponse(Long orderId, String status, Long riderId, boolean locationAvailable,
			Double latitude, Double longitude, Instant lastSeen, String dispatchIssue) {}
}
