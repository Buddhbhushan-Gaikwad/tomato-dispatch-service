package com.tomato.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateOrderRequest(
		@JsonProperty("restaurant_id")
		@NotNull Long restaurantId,
		@JsonProperty("delivery_address")
		@NotBlank String deliveryAddress,
		@JsonProperty("delivery_location")
		@NotNull @Valid Location deliveryLocation,
		@NotEmpty List<@Valid OrderLineRequest> items) {
	public record Location(
			@NotNull BigDecimal lat,
			@NotNull BigDecimal lng) {}
	public record OrderLineRequest(
			@JsonProperty("menu_item_id")
			@NotNull Long menuItemId,
			@Positive int quantity) {}
}
