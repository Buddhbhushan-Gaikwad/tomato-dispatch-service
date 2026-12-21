package com.tomato.order.entity;

import java.io.Serializable;
import java.util.Objects;

public class IdempotencyRecordId implements Serializable {
	private Long customer;
	private String idempotencyKey;
	protected IdempotencyRecordId() {}
	public IdempotencyRecordId(Long customer, String idempotencyKey) {
		this.customer = customer;
		this.idempotencyKey = idempotencyKey;
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) return true;
		if (!(other instanceof IdempotencyRecordId that)) return false;
		return Objects.equals(customer, that.customer)
				&& Objects.equals(idempotencyKey, that.idempotencyKey);
	}

	@Override
	public int hashCode() {
		return Objects.hash(customer, idempotencyKey);
	}
}
