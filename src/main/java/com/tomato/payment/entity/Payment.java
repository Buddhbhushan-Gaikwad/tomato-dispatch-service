package com.tomato.payment.entity;

import java.math.BigDecimal;
import java.time.Instant;

import com.tomato.order.entity.OrderRecord;
import jakarta.persistence.*;

@Entity
@Table(name = "payment")
public class Payment {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	private OrderRecord order;
	@OneToOne
	@JoinColumn(name = "source_event_id", unique = true)
	private PaymentWebhookEvent sourceEvent;
	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal amount;
	@Column(name = "currency_code", nullable = false, length = 3)
	private String currencyCode = "INR";
	@Column(nullable = false)
	private String status;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();
	@Column(nullable = false)
	private Instant updatedAt = Instant.now();

	protected Payment() {}
	public Payment(OrderRecord order, PaymentWebhookEvent event, BigDecimal amount, String status) {
		this.order = order;
		this.sourceEvent = event;
		this.amount = amount;
		this.status = status;
	}
	public Long getId() { return id; }
	public BigDecimal getAmount() { return amount; }
	public String getCurrencyCode() { return currencyCode; }
	public String getStatus() { return status; }
	public Instant getUpdatedAt() { return updatedAt; }
}
