package com.tomato.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderDetailResponse(
		Long id, String status, BigDecimal total, RestaurantSummary restaurant,
		String deliveryAddress, DeliveryLocation deliveryLocation,
		List<ItemSummary> items, Instant createdAt) {
	public record RestaurantSummary(Long id, String name, String address,
			BigDecimal latitude, BigDecimal longitude) {}
	public record DeliveryLocation(BigDecimal lat, BigDecimal lng) {}
	public record ItemSummary(Long menuItemId, String name, int quantity,
			BigDecimal unitPrice, BigDecimal subtotal) {}
}
