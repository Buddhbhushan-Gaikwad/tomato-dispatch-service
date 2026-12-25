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
				.map(RestaurantController::record)
				.toList();
	}

	@GetMapping("/{id}")
	public RecordRestaurant get(@PathVariable Long id) {
		Restaurant restaurant = restaurants.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Restaurant not found"));
		return record(restaurant);
	}

	private static RecordRestaurant record(Restaurant restaurant) {
		return new RecordRestaurant(restaurant.getId(), restaurant.getName(), restaurant.getAddress(),
			restaurant.getLatitude(), restaurant.getLongitude(), restaurant.isAcceptingOrders());
	}

	public record RecordRestaurant(Long id, String name, String address,
			java.math.BigDecimal latitude, java.math.BigDecimal longitude, boolean acceptingOrders) {}
}
