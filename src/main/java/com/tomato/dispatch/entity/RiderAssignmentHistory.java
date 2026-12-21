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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "rider_assignment_history")
public class RiderAssignmentHistory {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	private OrderRecord order;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "rider_id", nullable = false)
	private Rider rider;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "offer_id", nullable = false)
	private RiderOffer offer;
	@Column(nullable = false)
	private Instant assignedAt;
	@Column(nullable = false)
	private Instant releasedAt;
	@Column(nullable = false, length = 200)
	private String releaseReason;

	protected RiderAssignmentHistory() {}

	public RiderAssignmentHistory(RiderAssignment assignment, Instant releasedAt, String releaseReason) {
		this.order = assignment.getOrder();
		this.rider = assignment.getRider();
		this.offer = assignment.getOffer();
		this.assignedAt = assignment.getAssignedAt();
		this.releasedAt = releasedAt;
		this.releaseReason = releaseReason;
	}
}
