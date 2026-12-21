package com.tomato.order.entity;

import java.time.Instant;

import com.tomato.user.entity.Customer;
import jakarta.persistence.*;

@Entity
@Table(name = "idempotency_record")
@IdClass(IdempotencyRecordId.class)
public class IdempotencyRecord {
	@Id
	@ManyToOne
	@JoinColumn(name = "customer_id")
	private Customer customer;
	@Id
	@Column(name = "idempotency_key")
	private String idempotencyKey;
	@Column(name = "request_sha256", nullable = false)
	private byte[] requestSha256;
	@OneToOne
	@JoinColumn(name = "order_id", unique = true)
	private OrderRecord order;
	@Column(name = "response_snapshot", nullable = false, columnDefinition = "text")
	private String responseSnapshot;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected IdempotencyRecord() {}
	public IdempotencyRecord(Customer customer, String key, byte[] hash, OrderRecord order, String snapshot) {
		this.customer = customer;
		this.idempotencyKey = key;
		this.requestSha256 = hash;
		this.order = order;
		this.responseSnapshot = snapshot;
	}
	public byte[] getRequestSha256() { return requestSha256; }
	public String getResponseSnapshot() { return responseSnapshot; }
	public OrderRecord getOrder() { return order; }

	public Long customerId() { return customer.getId(); }
	public String idempotencyKey() { return idempotencyKey; }
}
