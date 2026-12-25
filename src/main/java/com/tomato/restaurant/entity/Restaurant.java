package com.tomato.restaurant.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.*;

@Entity
@Table(name = "restaurant")
public class Restaurant {
	@Id
	private Long id;
	@OneToOne
	@MapsId
	@JoinColumn(name = "id")
	private ActorIdentity actor;
	private String name;
	@Column(columnDefinition = "text")
	private String description;
	@Column(columnDefinition = "text")
	private String address;
	@Column(precision = 9, scale = 6)
	private java.math.BigDecimal latitude;
	@Column(precision = 9, scale = 6)
	private java.math.BigDecimal longitude;
	private boolean active;
	@Column(name = "accepting_orders", nullable = false)
	private boolean acceptingOrders = true;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column
	private Instant updatedAt = Instant.now();

	protected Restaurant() {}
	public Restaurant(ActorIdentity actor, String name, boolean active) {
		this(actor, name, null, null, null, null, active);
	}
	public Restaurant(ActorIdentity actor, String name, String description, String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude, boolean active) {
		this.actor = actor;
		this.name = name;
		this.description = description;
		this.address = address;
		this.latitude = latitude;
		this.longitude = longitude;
		this.active = active;
	}
	public Long getId() { return id; }
	public String getName() { return name; }
	public String getDescription() { return description; }
	public String getAddress() { return address; }
	public java.math.BigDecimal getLatitude() { return latitude; }
	public java.math.BigDecimal getLongitude() { return longitude; }
	public ActorIdentity getActor() { return actor; }
	public boolean isActive() { return active; }
	public boolean isAcceptingOrders() { return acceptingOrders; }
	public Instant getUpdatedAt() { return updatedAt; }
	public void update(String name, String description, String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
		this.name = name;
		this.description = description;
		this.address = address;
		this.latitude = latitude;
		this.longitude = longitude;
		this.updatedAt = Instant.now();
	}
	public void updateProfile(String name, String description, String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
		if (name != null) this.name = name;
		if (description != null) this.description = description;
		if (address != null) this.address = address;
		if (latitude != null) this.latitude = latitude;
		if (longitude != null) this.longitude = longitude;
		this.updatedAt = Instant.now();
	}
	public void setLocationIfMissing(java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
		if (this.latitude == null || this.longitude == null) {
			this.latitude = latitude;
			this.longitude = longitude;
			this.updatedAt = Instant.now();
		}
	}
	public void setAddressIfMissing(String address) {
		if (this.address == null || this.address.isBlank()) {
			this.address = address;
			this.updatedAt = Instant.now();
		}
	}
	public void setActive(boolean active) { this.active = active; this.updatedAt = Instant.now(); }
	public void setAcceptingOrders(boolean acceptingOrders) {
		this.acceptingOrders = acceptingOrders;
		this.updatedAt = Instant.now();
	}
}
