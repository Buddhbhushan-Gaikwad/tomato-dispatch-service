package com.tomato.payment.entity;

import java.math.BigDecimal;
import java.time.Instant;

import com.tomato.order.entity.OrderRecord;
import jakarta.persistence.*;

@Entity
@Table(name = "payment_webhook_event")
public class PaymentWebhookEvent {
	@Id
	@Column(name = "event_id")
	private String eventId;
	@Column(name = "event_type", nullable = false)
	private String eventType;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id")
	private OrderRecord order;
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal amount;
	@Column(name = "canonical_event_sha256", nullable = false)
	private byte[] canonicalHash;
	@Column(name = "received_at", nullable = false)
	private Instant receivedAt = Instant.now();
	@Column(name = "processed_at", nullable = false)
	private Instant processedAt;

	protected PaymentWebhookEvent() {}
	public PaymentWebhookEvent(String eventId, String eventType, OrderRecord order,
			BigDecimal amount, byte[] canonicalHash) {
		this.eventId = eventId;
		this.eventType = eventType;
		this.order = order;
		this.amount = amount;
		this.canonicalHash = canonicalHash;
		this.processedAt = Instant.now();
	}
	public String getEventId() { return eventId; }
	public OrderRecord getOrder() { return order; }
	public BigDecimal getAmount() { return amount; }
	public byte[] getCanonicalHash() { return canonicalHash; }
	public String getEventType() { return eventType; }
}
