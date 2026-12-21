package com.tomato.dispatch.entity;

import java.time.Instant;
import java.util.UUID;
import java.time.Duration;

import com.tomato.order.entity.OrderRecord;
import jakarta.persistence.*;

@Entity
@Table(name = "dispatch_outbox_event")
public class DispatchOutboxEvent {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Column(name = "event_key", nullable = false, unique = true)
	private UUID eventKey = UUID.randomUUID();
	@Column(name = "event_type", nullable = false)
	private String eventType = "DISPATCH_ORDER";
	@ManyToOne
	@JoinColumn(name = "order_id")
	private OrderRecord order;
	@Column(name = "payload", nullable = false, columnDefinition = "text")
	private String payload = "{}";
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column(nullable = false)
	private Instant availableAt = Instant.now();
	@Column(nullable = false)
	private int attemptCount;
	private UUID claimToken;
	private Instant claimUntil;
	private Instant processedAt;
	private Instant deadLetteredAt;
	private String lastError;

	protected DispatchOutboxEvent() {}
	public DispatchOutboxEvent(OrderRecord order) { this(order, Instant.now()); }
	public DispatchOutboxEvent(OrderRecord order, Instant createdAt) {
		this.order = order;
		this.createdAt = createdAt;
		this.availableAt = createdAt;
	}
	public Long getId() { return id; }
	public OrderRecord getOrder() { return order; }
	public Instant getAvailableAt() { return availableAt; }
	public int getAttemptCount() { return attemptCount; }
	public Instant getProcessedAt() { return processedAt; }
	public Instant getDeadLetteredAt() { return deadLetteredAt; }
	public void markProcessed(Instant now) { this.processedAt = now; }
	public void requeueAt(Instant time, int maxAttempts) {
		this.attemptCount++;
		this.lastError = "Assigned rider went offline before pickup";
		if (attemptCount >= maxAttempts) {
			this.deadLetteredAt = time;
		} else {
			this.processedAt = null;
			this.availableAt = time;
		}
	}
	public void retryAfter(Duration delay, String error, Instant now, int maxAttempts) {
		this.attemptCount++;
		this.lastError = error;
		if (attemptCount >= maxAttempts) {
			this.deadLetteredAt = now;
		} else {
			this.availableAt = now.plus(delay);
		}
	}
	public void retryAt(Instant time) { this.availableAt = time; }
}
