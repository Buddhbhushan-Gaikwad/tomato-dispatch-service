package com.tomato.rider.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.*;

@Entity
@Table(name = "rider")
public class Rider {
	@Id
	private Long id;
	@OneToOne
	@MapsId
	@JoinColumn(name = "id")
	private ActorIdentity actor;
	private int capacity;
	private boolean active;
	private boolean available;
	@Column(name = "active_assignment_count")
	private int activeAssignmentCount;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected Rider() {}
	public Rider(ActorIdentity actor, int capacity, boolean active, boolean available) {
		this.actor = actor;
		this.capacity = capacity;
		this.active = active;
		this.available = available;
	}
	public Long getId() { return id; }
	public ActorIdentity getActor() { return actor; }
	public int getCapacity() { return capacity; }
	public boolean isActive() { return active; }
	public boolean isAvailable() { return available; }
	public int getActiveAssignmentCount() { return activeAssignmentCount; }
	public void setCapacity(int capacity) { this.capacity = capacity; }
	public void setActive(boolean active) { this.active = active; }
	public void setAvailable(boolean available) { this.available = available; }
	public void setActiveAssignmentCount(int count) { this.activeAssignmentCount = count; }
}
