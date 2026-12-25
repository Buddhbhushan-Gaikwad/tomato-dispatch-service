package com.tomato.menu.entity;

import java.math.BigDecimal;
import java.time.Instant;

import com.tomato.restaurant.entity.Restaurant;
import jakarta.persistence.*;

@Entity
@Table(name = "menu_item")
public class MenuItem {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "restaurant_id")
	private Restaurant restaurant;
	@Column(nullable = false)
	private String name;
	@Column(columnDefinition = "text")
	private String description;
	@Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPrice;
	@Column(name = "currency_code", nullable = false, length = 3)
	private String currencyCode = "INR";
	private boolean available;
	@Column(nullable = false)
	private boolean deleted;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column
	private Instant updatedAt = Instant.now();

	protected MenuItem() {}
	public MenuItem(Restaurant restaurant, String name, BigDecimal unitPrice, boolean available) {
		this(restaurant, name, null, unitPrice, available);
	}
	public MenuItem(Restaurant restaurant, String name, String description, BigDecimal unitPrice, boolean available) {
		this.restaurant = restaurant;
		this.name = name;
		this.description = description;
		this.unitPrice = unitPrice;
		this.available = available;
	}
	public Long getId() { return id; }
	public Restaurant getRestaurant() { return restaurant; }
	public String getName() { return name; }
	public String getDescription() { return description; }
	public BigDecimal getUnitPrice() { return unitPrice; }
	public String getCurrencyCode() { return currencyCode; }
	public boolean isAvailable() { return available; }
	public boolean isDeleted() { return deleted; }
	public void update(String name, String description, BigDecimal unitPrice, boolean available) {
		this.name = name;
		this.description = description;
		this.unitPrice = unitPrice;
		this.available = available;
		this.updatedAt = Instant.now();
	}
	public void setAvailable(boolean available) { this.available = available; this.updatedAt = Instant.now(); }
	public void softDelete() {
		this.deleted = true;
		this.available = false;
		this.updatedAt = Instant.now();
	}
}
