package com.tomato.menu.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.menu.entity.MenuItem;

public interface MenuItemRepository extends JpaRepository<MenuItem, Long> {
	List<MenuItem> findByRestaurantIdAndAvailableTrueAndDeletedFalse(Long restaurantId);
	boolean existsByRestaurantIdAndNameIgnoreCase(Long restaurantId, String name);
	List<MenuItem> findByRestaurantIdAndDeletedFalse(Long restaurantId);
	List<MenuItem> findByRestaurantId(Long restaurantId);
}
