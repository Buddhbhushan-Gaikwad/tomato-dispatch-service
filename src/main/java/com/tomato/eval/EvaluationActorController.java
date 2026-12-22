package com.tomato.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.auth.AuthService;
import com.tomato.auth.dto.AuthResponse;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.Customer;
import com.tomato.user.service.AccountProvisioningService;

@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "tomato.eval.actors-enabled", havingValue = "true")
public class EvaluationActorController {
	private final AccountProvisioningService accounts;
	private final AuthService auth;
	private final RiderRepository riders;
	private final RestaurantRepository restaurants;
	private final com.tomato.user.repository.CustomerRepository customers;
	private final RiderLocationService locations;

	public EvaluationActorController(AccountProvisioningService accounts, AuthService auth,
			RiderRepository riders, RestaurantRepository restaurants,
			com.tomato.user.repository.CustomerRepository customers, RiderLocationService locations) {
		this.accounts = accounts;
		this.auth = auth;
		this.riders = riders;
		this.restaurants = restaurants;
		this.customers = customers;
		this.locations = locations;
	}

	@PostMapping("/actors")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public ActorResponse create(@Valid @RequestBody ActorRequest request) {
		List<RiderActorToken> riderActors = new ArrayList<>();
		List<ActorToken> restaurantActors = new ArrayList<>();
		List<ActorToken> customerActors = new ArrayList<>();

		for (int i = 0; i < request.riders(); i++) {
			String username = uniqueUsername("rider");
			String password = UUID.randomUUID().toString();
			AccountCredential account = accounts.create(username, "RIDER", password,
					"Evaluation Rider " + (i + 1), null);
			Rider rider = riders.save(new Rider(account.getActor(), request.riderCapacity(), true, true));
			locations.update(rider.getId(), request.near().lat(), request.near().lng());
			riderActors.add(new RiderActorToken(rider.getId(), auth.login(username, password).accessToken(),
					rider.getCapacity()));
		}

		for (int i = 0; i < request.restaurants(); i++) {
			String username = uniqueUsername("restaurant");
			String password = UUID.randomUUID().toString();
			AccountCredential account = accounts.create(username, "RESTAURANT", password,
					"Evaluation Restaurant " + (i + 1), null);
			NearLocation restaurantLocation = request.restaurantLocation() == null
					? request.near() : request.restaurantLocation();
			Restaurant restaurant = restaurants.save(new Restaurant(account.getActor(),
					"Evaluation Restaurant " + (i + 1), null, null,
					java.math.BigDecimal.valueOf(restaurantLocation.lat()),
					java.math.BigDecimal.valueOf(restaurantLocation.lng()), true));
			restaurantActors.add(new ActorToken(restaurant.getId(),
					auth.login(username, password).accessToken()));
		}

		for (int i = 0; i < request.customers(); i++) {
			String username = uniqueUsername("customer");
			String password = UUID.randomUUID().toString();
			AccountCredential account = accounts.create(username, "CUSTOMER", password,
					"Evaluation Customer " + (i + 1), null);
			Customer customer = customers.save(new Customer(account.getActor()));
			customerActors.add(new ActorToken(customer.getId(),
					auth.login(username, password).accessToken()));
		}

		return new ActorResponse(riderActors, restaurantActors, customerActors);
	}

	private String uniqueUsername(String type) {
		return type + "-" + UUID.randomUUID() + "@eval.local";
	}

	public record ActorRequest(
			@Min(0) @Max(100) int riders,
			@Min(0) @Max(100) int restaurants,
			@Min(0) @Max(100) int customers,
			@NotNull @Valid NearLocation near,
			@NotNull @Min(1) @Max(50) @JsonAlias("rider_capacity") Integer riderCapacity,
			@JsonAlias("restaurant_location") @Valid NearLocation restaurantLocation) {}
	public record NearLocation(@DecimalMin("-90") @DecimalMax("90") double lat,
			@DecimalMin("-180") @DecimalMax("180") double lng) {}
	public record RiderActorToken(Long id, String token, int capacity) {}
	public record ActorToken(Long id, String token) {}
	public record ActorResponse(List<RiderActorToken> riders, List<ActorToken> restaurants,
			List<ActorToken> customers) {}
}
