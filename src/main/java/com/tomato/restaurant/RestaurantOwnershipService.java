package com.tomato.restaurant;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;

@Service
public class RestaurantOwnershipService {
	private final RestaurantRepository restaurants;

	public RestaurantOwnershipService(RestaurantRepository restaurants) {
		this.restaurants = restaurants;
	}

	public Restaurant requireRestaurant(Authentication authentication) {
		return restaurants.findByActor_Subject(subject(authentication))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
						"Authenticated account is not associated with a restaurant"));
	}

	public Restaurant requireActiveRestaurant(Authentication authentication) {
		Restaurant restaurant = requireRestaurant(authentication);
		if (!restaurant.isActive()) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Restaurant account is inactive");
		}
		return restaurant;
	}

	public Restaurant lockActiveRestaurant(Authentication authentication) {
		Restaurant restaurant = restaurants.lockByActorSubject(subject(authentication))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
						"Authenticated account is not associated with a restaurant"));
		if (!restaurant.isActive()) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Restaurant account is inactive");
		}
		return restaurant;
	}

	public String subject(Authentication authentication) {
		return authentication.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : authentication.getName();
	}
}