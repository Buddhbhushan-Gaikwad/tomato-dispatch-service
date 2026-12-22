package com.tomato.tracking;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class TrackingStreamService {
	private static final Logger logger = LoggerFactory.getLogger(TrackingStreamService.class);

	private final ConcurrentHashMap<Long, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();

	public SseEmitter subscribe(long orderId, Object initialSnapshot) {
		SseEmitter emitter = new SseEmitter(0L);
		Set<SseEmitter> orderSubscribers =
				subscribers.computeIfAbsent(orderId, ignored -> new CopyOnWriteArraySet<>());
		orderSubscribers.add(emitter);
		emitter.onCompletion(() -> remove(orderId, emitter));
		emitter.onTimeout(() -> remove(orderId, emitter));
		emitter.onError(ignored -> remove(orderId, emitter));
		send(orderId, emitter, initialSnapshot);
		return emitter;
	}

	public void publishAfterCommit(long orderId, Object event) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			publish(orderId, event);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				publish(orderId, event);
			}
		});
	}

	public void publishStatusAfterCommit(long orderId, String status) {
		publishAfterCommit(orderId, new TrackingEvent("status", orderId, status,
				null, null, null, null, null, null, null, null, null));
	}

	public void publish(long orderId, Object event) {
		Set<SseEmitter> orderSubscribers = subscribers.get(orderId);
		if (orderSubscribers == null) return;
		for (SseEmitter emitter : orderSubscribers) send(orderId, emitter, event);
	}

	private void send(long orderId, SseEmitter emitter, Object data) {
		try {
			emitter.send(SseEmitter.event().name("tracking").data(data));
		} catch (IOException | IllegalStateException exception) {
			remove(orderId, emitter);
			emitter.completeWithError(exception);
			logger.debug("Removed disconnected tracking subscriber for order {}", orderId);
		}
	}

	private void remove(long orderId, SseEmitter emitter) {
		Set<SseEmitter> orderSubscribers = subscribers.get(orderId);
		if (orderSubscribers == null) return;
		orderSubscribers.remove(emitter);
		if (orderSubscribers.isEmpty()) subscribers.remove(orderId, orderSubscribers);
	}

	public record TrackingEvent(String eventType, Long orderId, String status,
			Long riderId, Boolean locationAvailable, Double latitude, Double longitude,
			java.time.Instant lastSeen, Double distanceToNextStopKm,
			Double estimatedRoadDistanceKm, Integer etaMinutes, String etaBasis) {}
}
