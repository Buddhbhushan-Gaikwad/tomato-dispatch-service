package com.tomato.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderDetailResponse(
		Long id, String status, BigDecimal total, RestaurantSummary restaurant,
		List<ItemSummary> items, Instant createdAt) {
	public record RestaurantSummary(Long id, String name) {}
	public record ItemSummary(Long menuItemId, String name, int quantity,
			BigDecimal unitPrice, BigDecimal subtotal) {}
}
