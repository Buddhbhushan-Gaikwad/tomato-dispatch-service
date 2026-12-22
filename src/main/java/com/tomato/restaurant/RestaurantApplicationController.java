package com.tomato.restaurant;

import java.math.BigDecimal;

import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.service.AccountProvisioningService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantApplicationController {
	private final AccountProvisioningService accounts;
	private final RestaurantRepository restaurants;

	public RestaurantApplicationController(AccountProvisioningService accounts,
			RestaurantRepository restaurants) {
		this.accounts = accounts;
		this.restaurants = restaurants;
	}

	@PostMapping("/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public RestaurantApplicationResponse applyForRestaurant(
			@Valid @RequestBody RestaurantApplicationRequest request) {
		AccountCredential credential = accounts.create(request.email(), "RESTAURANT_APPLICANT", request.password(),
				request.ownerName(), request.phone());
		credential.setEnabled(false);
		Restaurant restaurant = restaurants.save(new Restaurant(credential.getActor(), request.name(),
				request.description(), request.address(), request.latitude(), request.longitude(),
				false));
		return new RestaurantApplicationResponse(restaurant.getId(), "PENDING");
	}

	public record RestaurantApplicationRequest(
			@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 12, max = 200) String password,
			@NotBlank @Size(max = 200) String ownerName,
			@NotBlank @Size(min = 7, max = 40) String phone,
			@NotBlank @Size(max = 200) String name,
			@Size(max = 2000) String description,
			@NotBlank @Size(max = 500) String address,
			@NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
			@NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude) {}

	public record RestaurantApplicationResponse(Long restaurantId, String status) {}
}
