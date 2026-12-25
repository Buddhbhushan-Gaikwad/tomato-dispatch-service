package com.tomato.restaurant.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "restaurant_deactivation_request")
public class RestaurantDeactivationRequest {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "restaurant_id", nullable = false)
	private Restaurant restaurant;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "requested_by_id", nullable = false)
	private ActorIdentity requestedBy;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private DeactivationRequestStatus status = DeactivationRequestStatus.PENDING;
	@Column(name = "accepting_orders_before", nullable = false)
	private boolean acceptingOrdersBefore;
	@Column(name = "pending_order_count", nullable = false)
	private int pendingOrderCount;
	@Column(name = "active_dispatch_count", nullable = false)
	private int activeDispatchCount;
	@Column(name = "requested_at", nullable = false)
	private Instant requestedAt = Instant.now();
	@Column(name = "reviewed_at")
	private Instant reviewedAt;
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "reviewed_by_id")
	private ActorIdentity reviewedBy;
	@Column(name = "review_note", length = 1000)
	private String reviewNote;

	protected RestaurantDeactivationRequest() {}

	public RestaurantDeactivationRequest(Restaurant restaurant, ActorIdentity requestedBy,
			boolean acceptingOrdersBefore, int pendingOrderCount, int activeDispatchCount) {
		this.restaurant = restaurant;
		this.requestedBy = requestedBy;
		this.acceptingOrdersBefore = acceptingOrdersBefore;
		this.pendingOrderCount = pendingOrderCount;
		this.activeDispatchCount = activeDispatchCount;
	}

	public Long getId() { return id; }
	public Restaurant getRestaurant() { return restaurant; }
	public ActorIdentity getRequestedBy() { return requestedBy; }
	public DeactivationRequestStatus getStatus() { return status; }
	public boolean wasAcceptingOrders() { return acceptingOrdersBefore; }
	public int getPendingOrderCount() { return pendingOrderCount; }
	public int getActiveDispatchCount() { return activeDispatchCount; }
	public Instant getRequestedAt() { return requestedAt; }
	public Instant getReviewedAt() { return reviewedAt; }
	public ActorIdentity getReviewedBy() { return reviewedBy; }
	public String getReviewNote() { return reviewNote; }

	public void review(DeactivationRequestStatus decision, ActorIdentity reviewer, String note) {
		if (decision == DeactivationRequestStatus.PENDING) {
			throw new IllegalArgumentException("A review must make a final decision");
		}
		this.status = decision;
		this.reviewedBy = reviewer;
		this.reviewedAt = Instant.now();
		this.reviewNote = note;
	}
}