package com.tomato.rider;

import java.util.List;
import java.time.Clock;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.common.exception.ConflictException;
import com.tomato.dispatch.entity.RiderAssignment;
import com.tomato.dispatch.entity.RiderOffer;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.RiderOfferRepository;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.dto.AvailabilityRequest;
import com.tomato.rider.dto.LocationRequest;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;

@RestController
@RequestMapping("/api/riders")
public class RiderController {
	private final RiderRepository riders;
	private final com.tomato.user.repository.AccountCredentialRepository credentials;
	private final RiderOfferRepository offers;
	private final RiderAssignmentRepository assignments;
	private final RiderLocationService locations;
	private final OrderRepository orders;
	private final DispatchOutboxEventRepository outbox;
	private final Clock clock;

	public RiderController(RiderRepository riders,
			com.tomato.user.repository.AccountCredentialRepository credentials, RiderOfferRepository offers,
			RiderAssignmentRepository assignments, RiderLocationService locations,
			OrderRepository orders, DispatchOutboxEventRepository outbox, Clock clock) {
		this.riders = riders;
		this.credentials = credentials;
		this.offers = offers;
		this.assignments = assignments;
		this.locations = locations;
		this.orders = orders;
		this.outbox = outbox;
		this.clock = clock;
	}

	@GetMapping("/me")
	@PreAuthorize("hasRole('RIDER')")
	@Transactional(readOnly = true)
	public RiderProfile me(Authentication auth) {
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		Rider rider = riders.findByActor_Subject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Rider profile not found"));
		return profile(rider);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasRole('RIDER')")
	@Transactional(readOnly = true)
	public RiderProfile profile(Authentication auth, @PathVariable Long id) {
		return profile(owned(auth, id));
	}

	@PutMapping("/{id}/availability")
	@PreAuthorize("hasRole('RIDER')")
	@Transactional
	public void availability(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody AvailabilityRequest request) {
		Rider rider = riders.lockById(owned(auth, id).getId())
				.orElseThrow(() -> new ApiNotFoundException("Rider not found"));
		rider.setAvailable(request.available());
	}

	@RequestMapping(path = "/{id}/location",
			method = {RequestMethod.POST, RequestMethod.PUT})
	@PreAuthorize("hasRole('RIDER')")
	@org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
	public void location(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody LocationRequest request) {
		owned(auth, id);
		if (request.lat().doubleValue() < -90 || request.lat().doubleValue() > 90
				|| request.lng().doubleValue() < -180 || request.lng().doubleValue() > 180) {
			throw new IllegalArgumentException("Invalid location");
		}
		locations.update(id, request.lat().doubleValue(), request.lng().doubleValue());
	}

	@GetMapping("/{id}/offers")
	@PreAuthorize("hasRole('RIDER')")
	public OfferList offers(Authentication auth, @PathVariable Long id) {
		owned(auth, id);
		var pending = offers.findByRiderIdAndAcceptedAtIsNullAndExpiredAtIsNullAndRejectedAtIsNullOrderByCreatedAtDesc(id).stream()
				.filter(offer -> offer.getExpiresAt().isAfter(clock.instant()))
				.map(offer -> new Offer(offer.getId().toString(), offer.getOrder().getId().toString()))
				.toList();
		return new OfferList(pending);
	}

	@PostMapping("/{id}/offers/{offerId}/accept")
	@PreAuthorize("hasRole('RIDER')")
	@Transactional
	public Offer accept(Authentication auth, @PathVariable Long id, @PathVariable Long offerId) {
		owned(auth, id);
		RiderOffer found = offers.findByIdAndRiderId(offerId, id)
				.orElseThrow(() -> new ApiNotFoundException("Offer not found"));
		var order = orders.lockById(found.getOrder().getId())
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		Rider rider = riders.lockById(id).orElseThrow(() -> new ApiNotFoundException("Rider not found"));
		RiderOffer offer = offers.lockByIdAndRiderId(offerId, id)
				.orElseThrow(() -> new ApiNotFoundException("Offer not found"));
		if (!offer.isPending()) throw new ConflictException("Offer is no longer available");
		java.time.Instant now = clock.instant();
		if (!offer.getExpiresAt().isAfter(now)) {
			offer.expire(now);
			throw new ConflictException("Offer expired");
		}
		if (order.getStatus() != OrderStatus.READY) throw new ConflictException("Order is not ready for pickup");
		if (!rider.isActive() || !rider.isAvailable() || !locations.isFresh(id)) {
			throw new ConflictException("Rider is no longer available or location is stale");
		}
		if (rider.getActiveAssignmentCount() >= rider.getCapacity()) throw new ConflictException("Rider at capacity");
		if (assignments.findByOrderId(offer.getOrder().getId()).isPresent()) {
			throw new ConflictException("Order already assigned");
		}
		offer.accept(now);
		rider.setActiveAssignmentCount(rider.getActiveAssignmentCount() + 1);
		assignments.save(new RiderAssignment(offer.getOrder(), rider, offer, now));
		outbox.findByOrderIdAndEventType(order.getId(), "DISPATCH_ORDER")
				.ifPresent(event -> event.markProcessed(now));
		return new Offer(offer.getId().toString(), offer.getOrder().getId().toString());
	}

	@PostMapping("/{id}/offers/{offerId}/reject")
	@PreAuthorize("hasRole('RIDER')")
	@Transactional
	public Offer reject(Authentication auth, @PathVariable Long id, @PathVariable Long offerId) {
		owned(auth, id);
		RiderOffer found = offers.findByIdAndRiderId(offerId, id)
				.orElseThrow(() -> new ApiNotFoundException("Offer not found"));
		var order = orders.lockById(found.getOrder().getId())
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		RiderOffer offer = offers.lockByIdAndRiderId(offerId, id)
				.orElseThrow(() -> new ApiNotFoundException("Offer not found"));
		java.time.Instant now = clock.instant();
		if (!offer.isPending()) throw new ConflictException("Offer is no longer available");
		if (!offer.getExpiresAt().isAfter(now)) throw new ConflictException("Offer expired");
		if (order.getStatus() != OrderStatus.READY) throw new ConflictException("Order is not ready for pickup");
		offer.reject(now);
		outbox.findByOrderIdAndEventType(order.getId(), "DISPATCH_ORDER")
				.ifPresent(event -> event.retryAt(now));
		return new Offer(offer.getId().toString(), offer.getOrder().getId().toString());
	}

	private Rider owned(Authentication auth, Long id) {
		Rider rider = riders.findById(id).orElseThrow(() -> new ApiNotFoundException("Rider not found"));
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		if (!rider.getActor().getSubject().equals(subject)) {
			throw new org.springframework.security.access.AccessDeniedException("Forbidden");
		}
		return rider;
	}

	private RiderProfile profile(Rider rider) {
		var credential = credentials.findById(rider.getId())
				.orElseThrow(() -> new ApiNotFoundException("Rider credentials not found"));
		return new RiderProfile(rider.getId(), rider.getActor().getDisplayName(),
				credential.getUsername(), rider.getActor().getPhone(), rider.getCapacity(),
				rider.isActive(), rider.isAvailable(), rider.getActiveAssignmentCount(),
				locations.lastSeen(rider.getId()));
	}

	public record Offer(String offerId, String orderId) {}
	public record OfferList(List<Offer> offers) {}
	public record RiderProfile(Long riderId, String name, String email, String phone, int capacity,
			boolean active, boolean available, int activeAssignments, java.time.Instant lastSeen) {}
}
