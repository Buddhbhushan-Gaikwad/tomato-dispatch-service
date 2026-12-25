package com.tomato.menu;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.menu.dto.MenuDtos.MenuItemRequest;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.restaurant.entity.Restaurant;

@Service
public class MenuManagementService {
	private final MenuItemRepository menuItems;

	public MenuManagementService(MenuItemRepository menuItems) {
		this.menuItems = menuItems;
	}

	@Transactional
	public MenuItem addMenuItem(Restaurant restaurant, MenuItemRequest request) {
		return menuItems.save(new MenuItem(restaurant, request.name(), request.description(),
				money(request.unitPrice()), request.available()));
	}

	@Transactional(readOnly = true)
	public List<MenuItem> getMenu(Long restaurantId) {
		return menuItems.findByRestaurantIdAndDeletedFalse(restaurantId);
	}

	@Transactional(readOnly = true)
	public MenuItem getMenuItem(Long restaurantId, Long itemId) {
		return findItemForRestaurant(restaurantId, itemId);
	}

	@Transactional(readOnly = true)
	public MenuItem findItemForRestaurant(Long restaurantId, Long itemId) {
		MenuItem item = menuItems.findById(itemId)
				.orElseThrow(() -> new ApiNotFoundException("Menu item not found"));
		if (item.isDeleted()) {
			throw new ApiNotFoundException("Menu item not found");
		}
		if (!item.getRestaurant().getId().equals(restaurantId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Menu item belongs to another restaurant");
		}
		return item;
	}

	@Transactional
	public MenuItem updateMenuItem(MenuItem item, MenuItemRequest request) {
		item.update(request.name(), request.description(), money(request.unitPrice()), request.available());
		return item;
	}

	@Transactional
	public MenuItem updateAvailability(MenuItem item, boolean available) {
		item.setAvailable(available);
		return item;
	}

	@Transactional
	public void deleteMenuItem(MenuItem item) {
		item.softDelete();
	}

	private BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.UNNECESSARY);
	}
}