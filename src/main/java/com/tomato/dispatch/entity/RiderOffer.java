package com.tomato.dispatch.entity;

import java.time.Instant;

import com.tomato.order.entity.OrderRecord;
import com.tomato.rider.entity.Rider;
import jakarta.persistence.*;

@Entity
@Table(name = "rider_offer")
public class RiderOffer {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private OrderRecord order;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private Rider rider;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column(nullable = false)
	private Instant expiresAt;
	private Instant acceptedAt;
	private Instant expiredAt;
	private Instant rejectedAt;

	protected RiderOffer() {}
	public RiderOffer(OrderRecord order, Rider rider) {
		this(order, rider, Instant.now());
	}
	public RiderOffer(OrderRecord order, Rider rider, Instant createdAt) {
		this.order = order;
		this.rider = rider;
		this.createdAt = createdAt;
		this.expiresAt = createdAt.plusSeconds(30);
	}
	public Long getId() { return id; }
	public OrderRecord getOrder() { return order; }
	public Rider getRider() { return rider; }
	public Instant getExpiresAt() { return expiresAt; }
	public Instant getAcceptedAt() { return acceptedAt; }
	public Instant getExpiredAt() { return expiredAt; }
	public Instant getRejectedAt() { return rejectedAt; }
	public Instant getCreatedAt() { return createdAt; }
	public boolean isPending() { return acceptedAt == null && expiredAt == null && rejectedAt == null; }
	public void accept(Instant now) { this.acceptedAt = now; }
	public void expire(Instant now) { this.expiredAt = now; }
	public void reject(Instant now) { this.rejectedAt = now; }
}
