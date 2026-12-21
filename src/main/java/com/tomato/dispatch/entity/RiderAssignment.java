package com.tomato.dispatch.entity;

import java.time.Instant;

import com.tomato.order.entity.OrderRecord;
import com.tomato.rider.entity.Rider;
import jakarta.persistence.*;

@Entity
@Table(name = "rider_assignment")
public class RiderAssignment {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@OneToOne
	@JoinColumn(name = "order_id", nullable = false, unique = true)
	private OrderRecord order;
	@ManyToOne
	@JoinColumn(name = "rider_id", nullable = false)
	private Rider rider;
	@OneToOne
	@JoinColumn(name = "offer_id", nullable = false, unique = true)
	private RiderOffer offer;
	@Column(nullable = false)
	private Instant assignedAt = Instant.now();

	protected RiderAssignment() {}
	public RiderAssignment(OrderRecord order, Rider rider, RiderOffer offer) {
		this(order, rider, offer, Instant.now());
	}
	public RiderAssignment(OrderRecord order, Rider rider, RiderOffer offer, Instant assignedAt) {
		this.order = order;
		this.rider = rider;
		this.offer = offer;
		this.assignedAt = assignedAt;
	}
	public Rider getRider() { return rider; }
	public OrderRecord getOrder() { return order; }
	public RiderOffer getOffer() { return offer; }
	public Instant getAssignedAt() { return assignedAt; }
}
