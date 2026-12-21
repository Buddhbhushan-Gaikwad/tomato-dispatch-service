package com.tomato.restaurant;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.common.exception.ApiNotFoundException;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantController {
	private final RestaurantRepository restaurants;

	public RestaurantController(RestaurantRepository restaurants) {
		this.restaurants = restaurants;
	}

	@GetMapping
	public List<RecordRestaurant> list() {
		return restaurants.findByActiveTrue().stream()
				.map(r -> new RecordRestaurant(r.getId(), r.getName()))
				.toList();
	}

	@GetMapping("/{id}")
	public RecordRestaurant get(@PathVariable Long id) {
		Restaurant restaurant = restaurants.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Restaurant not found"));
		return new RecordRestaurant(restaurant.getId(), restaurant.getName());
	}

	public record RecordRestaurant(Long id, String name) {}
}
