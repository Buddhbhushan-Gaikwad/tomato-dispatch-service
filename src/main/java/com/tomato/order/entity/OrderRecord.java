package com.tomato.order.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.tomato.restaurant.entity.Restaurant;
import com.tomato.user.entity.Customer;
import jakarta.persistence.*;

@Entity
@Table(name = "order_record")
public class OrderRecord {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private Customer customer;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private Restaurant restaurant;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private OrderStatus status = OrderStatus.PLACED;
	@Column(nullable = false)
	private String deliveryAddress;
	@Column(nullable = false, precision = 9, scale = 6)
	private BigDecimal deliveryLat;
	@Column(nullable = false, precision = 9, scale = 6)
	private BigDecimal deliveryLng;
	@Column(nullable = false, length = 3)
	private String currencyCode = "INR";
	@Column(nullable = false)
	private String pricingPolicyVersion = "local-v1";
	@Column(nullable = false, columnDefinition = "text")
	private String pricingPolicySnapshot = "{}";
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal itemSubtotal;
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal deliveryFee;
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal taxAmount;
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal total;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column(nullable = false)
	private Instant updatedAt = Instant.now();
	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<OrderItem> items = new ArrayList<>();

	protected OrderRecord() {}
	public OrderRecord(Customer customer, Restaurant restaurant, String address,
			BigDecimal lat, BigDecimal lng, BigDecimal itemSubtotal,
			BigDecimal deliveryFee, BigDecimal taxAmount) {
		this.customer = customer;
		this.restaurant = restaurant;
		this.deliveryAddress = address;
		this.deliveryLat = lat;
		this.deliveryLng = lng;
		this.itemSubtotal = itemSubtotal;
		this.deliveryFee = deliveryFee;
		this.taxAmount = taxAmount;
		this.total = itemSubtotal.add(deliveryFee).add(taxAmount).setScale(2, java.math.RoundingMode.HALF_UP);
	}
	public Long getId() { return id; }
	public Customer getCustomer() { return customer; }
	public Restaurant getRestaurant() { return restaurant; }
	public OrderStatus getStatus() { return status; }
	public BigDecimal getTotal() { return total; }
	public String getCurrencyCode() { return currencyCode; }
	public String getDeliveryAddress() { return deliveryAddress; }
	public BigDecimal getDeliveryLat() { return deliveryLat; }
	public BigDecimal getDeliveryLng() { return deliveryLng; }
	public Instant getCreatedAt() { return createdAt; }
	public List<OrderItem> getItems() { return items; }
	public void setStatus(OrderStatus status) {
		this.status = status;
		this.updatedAt = Instant.now();
	}
}
