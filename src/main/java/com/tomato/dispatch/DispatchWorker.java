package com.tomato.dispatch;

import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.dispatch.entity.DispatchOutboxEvent;
import com.tomato.dispatch.entity.DispatchException;
import com.tomato.dispatch.entity.RiderAssignment;
import com.tomato.dispatch.entity.RiderAssignmentHistory;
import com.tomato.dispatch.entity.RiderOffer;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentHistoryRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.RiderOfferRepository;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.repository.RiderRepository;

@Component
public class DispatchWorker {
	private static final int MAX_ATTEMPTS = 12;

	private final DispatchOutboxEventRepository outbox;
	private final RiderAssignmentRepository assignments;
	private final RiderRepository riders;
	private final RiderOfferRepository offers;
	private final RiderLocationService locations;
	private final OrderRepository orders;
	private final RiderAssignmentHistoryRepository assignmentHistory;
	private final DispatchExceptionRepository dispatchExceptions;
	private final Clock clock;
	private final double maximumRadiusKm;

	public DispatchWorker(DispatchOutboxEventRepository outbox,
			RiderAssignmentRepository assignments, RiderRepository riders,
			RiderOfferRepository offers, RiderLocationService locations, OrderRepository orders,
			RiderAssignmentHistoryRepository assignmentHistory,
			DispatchExceptionRepository dispatchExceptions, Clock clock,
			@Value("${tomato.dispatch.maximum-radius-km:20}") double maximumRadiusKm) {
		this.outbox = outbox;
		this.assignments = assignments;
		this.riders = riders;
		this.offers = offers;
		this.locations = locations;
		this.orders = orders;
		this.assignmentHistory = assignmentHistory;
		this.dispatchExceptions = dispatchExceptions;
		this.clock = clock;
		this.maximumRadiusKm = maximumRadiusKm;
	}

	@Scheduled(fixedDelayString = "${TOMATO_DISPATCH_POLL_MS:5000}")
	@Transactional
	public void dispatchDueEvents() {
		Instant now = clock.instant();
		releaseOfflineRiders(now);
		recordPickedUpOfflineRiders(now);
		List<DispatchOutboxEvent> due = outbox.findDue(now, PageRequest.of(0, 20));
		for (DispatchOutboxEvent event : due) process(event, now);
	}

	private void process(DispatchOutboxEvent event, Instant now) {
		var order = event.getOrder();
		if (event.getProcessedAt() != null || event.getDeadLetteredAt() != null) return;
		if (order.getStatus() != OrderStatus.READY || assignments.findByOrderId(order.getId()).isPresent()) {
			event.markProcessed(now);
			return;
		}

		var openOffer = offers.lockPendingByOrderId(order.getId());
		if (openOffer.isPresent()) {
			RiderOffer offer = openOffer.get();
			if (offer.getExpiresAt().isAfter(now)) {
				event.retryAt(offer.getExpiresAt());
				return;
			}
			offer.expire(now);
			event.retryAfter(Duration.ZERO, "Rider offer expired", now, MAX_ATTEMPTS);
			if (event.getDeadLetteredAt() != null) return;
		}

		var restaurant = order.getRestaurant();
		if (restaurant.getLatitude() == null || restaurant.getLongitude() == null) {
			event.retryAfter(Duration.ofSeconds(30), "Restaurant pickup coordinates are missing",
					now, MAX_ATTEMPTS);
			return;
		}
		var eligible = locations.nearby(restaurant.getLatitude().doubleValue(),
				restaurant.getLongitude().doubleValue(), maximumRadiusKm);
		for (var candidate : eligible) {
			var riderOptional = riders.findById(candidate.riderId());
			if (riderOptional.isEmpty()) continue;
			var rider = riderOptional.get();
			if (!rider.isActive() || !rider.isAvailable()
					|| rider.getActiveAssignmentCount() >= rider.getCapacity()
					|| offers.existsByOrderIdAndRiderId(order.getId(), rider.getId())) {
				continue;
			}
			RiderOffer offer = offers.save(new RiderOffer(order, rider, now));
			event.retryAt(offer.getExpiresAt());
			return;
		}

		long delaySeconds = Math.min(60, 5L << Math.min(event.getAttemptCount(), 3));
		event.retryAfter(Duration.ofSeconds(delaySeconds),
				"No fresh eligible rider location found", now, MAX_ATTEMPTS);
	}

	private void releaseOfflineRiders(Instant now) {
		for (RiderAssignment assignment : assignments.findByOrderStatus(OrderStatus.READY)) {
			var order = orders.lockById(assignment.getOrder().getId()).orElse(null);
			if (order == null || order.getStatus() != OrderStatus.READY) continue;
			var rider = riders.lockById(assignment.getRider().getId()).orElse(null);
			if (rider == null || (rider.isActive() && rider.isAvailable() && locations.isFresh(rider.getId()))) continue;
			assignmentHistory.save(new RiderAssignmentHistory(assignment, now,
					"Rider offline before pickup"));
			assignments.delete(assignment);
			assignments.flush();
			rider.setActiveAssignmentCount(Math.max(0, rider.getActiveAssignmentCount() - 1));
			outbox.findByOrderIdAndEventType(order.getId(), "DISPATCH_ORDER")
					.ifPresent(event -> event.requeueAt(now, MAX_ATTEMPTS));
		}
	}

	private void recordPickedUpOfflineRiders(Instant now) {
		for (RiderAssignment assignment : assignments.findByOrderStatus(OrderStatus.PICKED_UP)) {
			var order = orders.lockById(assignment.getOrder().getId()).orElse(null);
			if (order == null || order.getStatus() != OrderStatus.PICKED_UP) continue;
			var rider = riders.lockById(assignment.getRider().getId()).orElse(null);
			if (rider == null || (rider.isActive() && locations.isFresh(rider.getId()))) continue;
			if (dispatchExceptions.findByOrderId(order.getId()).isEmpty()) {
				dispatchExceptions.save(new DispatchException(order, rider,
						"Assigned rider is offline after pickup", now));
			}
		}
	}
}
