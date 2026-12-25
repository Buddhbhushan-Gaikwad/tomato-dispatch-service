package com.tomato.menu.dto;

import java.math.BigDecimal;

import com.tomato.menu.entity.MenuItem;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class MenuDtos {
	private MenuDtos() {}

	public record MenuItemRequest(
			@NotBlank @Size(max = 200) String name,
			@Size(max = 2000) String description,
			@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
			@NotNull Boolean available) {}

	public record MenuAvailabilityRequest(@NotNull Boolean available) {}

	public record MenuResponse(Long id, String name, String description, BigDecimal unitPrice, boolean available) {
		public static MenuResponse from(MenuItem item) {
			return new MenuResponse(item.getId(), item.getName(), item.getDescription(),
					item.getUnitPrice(), item.isAvailable());
		}
	}
}