package com.tomato.menu;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.common.exception.ApiNotFoundException;

@RestController
@RequestMapping("/api/restaurants/{restaurantId}/menu")
public class MenuController {
	private final MenuItemRepository menuItems;
	private final RestaurantRepository restaurants;

	public MenuController(MenuItemRepository menuItems, RestaurantRepository restaurants) {
		this.menuItems = menuItems;
		this.restaurants = restaurants;
	}

	@GetMapping
	public List<MenuResponse> list(@PathVariable Long restaurantId) {
		if (!restaurants.existsById(restaurantId)) {
			throw new ApiNotFoundException("Restaurant not found");
		}
		List<com.tomato.menu.entity.MenuItem> items =
				menuItems.findByRestaurantIdAndAvailableTrue(restaurantId);
		if (items.isEmpty()) return List.of();
		return items.stream().map(item -> new MenuResponse(
				item.getId(), item.getName(), item.getUnitPrice(), item.getCurrencyCode()))
				.toList();
	}

	public record MenuResponse(Long id, String name, BigDecimal unitPrice, String currencyCode) {}
}
