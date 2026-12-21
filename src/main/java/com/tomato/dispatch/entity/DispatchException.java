package com.tomato.dispatch.entity;

import java.time.Instant;

import com.tomato.order.entity.OrderRecord;
import com.tomato.rider.entity.Rider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "dispatch_exception")
public class DispatchException {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false, unique = true)
	private OrderRecord order;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "rider_id", nullable = false)
	private Rider rider;
	@Column(nullable = false, length = 200)
	private String reason;
	@Column(nullable = false)
	private Instant occurredAt = Instant.now();

	protected DispatchException() {}

	public DispatchException(OrderRecord order, Rider rider, String reason, Instant occurredAt) {
		this.order = order;
		this.rider = rider;
		this.reason = reason;
		this.occurredAt = occurredAt;
	}

	public String getReason() { return reason; }
	public Instant getOccurredAt() { return occurredAt; }
}
