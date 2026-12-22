package com.tomato.admin;

import java.math.BigDecimal;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.service.AccountProvisioningService;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {
	private final ActorIdentityRepository actors;
	private final RestaurantRepository restaurants;
	private final MenuItemRepository menuItems;
	private final RiderRepository riders;
	private final AccountCredentialRepository credentials;
	private final AccountProvisioningService accountProvisioning;
	private final AdminAuditService audit;

	public AdminController(ActorIdentityRepository actors, RestaurantRepository restaurants,
			MenuItemRepository menuItems, RiderRepository riders, AccountCredentialRepository credentials,
			AccountProvisioningService accountProvisioning, AdminAuditService audit) {
		this.actors = actors;
		this.restaurants = restaurants;
		this.menuItems = menuItems;
		this.riders = riders;
		this.credentials = credentials;
		this.accountProvisioning = accountProvisioning;
		this.audit = audit;
	}

	@PostMapping("/restaurants")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public RestaurantResponse restaurant(Authentication auth, @Valid @RequestBody RestaurantRequest request) {
		String subject = request.subject() == null || request.subject().isBlank()
				? "restaurant-" + UUID.randomUUID() : request.subject().trim();
		ActorIdentity actor = actors.findBySubject(subject)
				.orElseGet(() -> actors.save(new ActorIdentity(subject)));
		Restaurant restaurant = restaurants.save(new Restaurant(actor, request.name(),
				request.description(), request.address(), request.latitude(), request.longitude(), true));
		audit.record(auth, "RESTAURANT_CREATED", "RESTAURANT", restaurant.getId().toString(),
				Map.of("name", restaurant.getName()));
		return restaurant(restaurant);
	}

	@PatchMapping("/restaurants/{id}/active")
	@Transactional
	public RestaurantResponse active(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody ActiveRequest request) {
		Restaurant restaurant = restaurants.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Restaurant not found"));
		boolean previous = restaurant.isActive();
		restaurant.setActive(request.active());
		credentials.findById(id).ifPresent(credential -> {
			if (request.active() && credential.getRole().equals("RESTAURANT_APPLICANT")) {
				credential.setRole("RESTAURANT");
			}
			credential.setEnabled(request.active());
		});
		audit.record(auth, "RESTAURANT_ACTIVE_CHANGED", "RESTAURANT", id.toString(),
				Map.of("from", previous, "to", request.active()));
		return restaurant(restaurant);
	}

	@GetMapping("/restaurant-applications")
	@Transactional(readOnly = true)
	public List<RestaurantApplicationReview> restaurantApplications() {
		return credentials.findByRoleOrderByUsername("RESTAURANT_APPLICANT").stream()
				.map(credential -> restaurants.findById(credential.getId())
						.orElseThrow(() -> new IllegalStateException("Restaurant application profile is missing")))
				.map(restaurant -> new RestaurantApplicationReview(restaurant.getId(), restaurant.getName(),
						restaurant.getDescription(), restaurant.getAddress(), restaurant.getLatitude(),
						restaurant.getLongitude(), restaurant.getActor().getDisplayName(),
						restaurant.getActor().getSubject(), restaurant.getActor().getPhone(), "PENDING"))
				.toList();
	}

	@PostMapping({"/restaurants/{id}/menu-items", "/restaurants/{id}/menu"})
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public MenuResponse menu(Authentication auth, @PathVariable Long id, @Valid @RequestBody MenuRequest request) {
		Restaurant restaurant = restaurants.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Restaurant not found"));
		MenuItem item = menuItems.save(new MenuItem(restaurant, request.name(),
				request.description(), money(request.unitPrice()), request.available()));
		audit.record(auth, "MENU_ITEM_CREATED", "MENU_ITEM", item.getId().toString(),
				Map.of("restaurantId", id, "name", item.getName(), "unitPrice", item.getUnitPrice()));
		return menu(item);
	}

	@PatchMapping("/restaurants/{id}/menu-items/{itemId}")
	@Transactional
	public MenuResponse updateMenu(Authentication auth, @PathVariable Long id, @PathVariable Long itemId,
			@Valid @RequestBody MenuUpdateRequest request) {
		MenuItem item = itemForRestaurant(id, itemId);
		Map<String, Object> previous = Map.of("name", item.getName(),
				"unitPrice", item.getUnitPrice(), "available", item.isAvailable());
		item.update(request.name(), request.description(), money(request.unitPrice()), request.available());
		audit.record(auth, "MENU_ITEM_UPDATED", "MENU_ITEM", itemId.toString(),
				Map.of("from", previous, "to", Map.of("name", item.getName(),
						"unitPrice", item.getUnitPrice(), "available", item.isAvailable())));
		return menu(item);
	}

	@PatchMapping("/restaurants/{id}/menu-items/{itemId}/availability")
	@Transactional
	public MenuResponse availability(Authentication auth, @PathVariable Long id, @PathVariable Long itemId,
			@Valid @RequestBody AvailabilityRequest request) {
		MenuItem item = itemForRestaurant(id, itemId);
		boolean previous = item.isAvailable();
		item.setAvailable(request.available());
		audit.record(auth, "MENU_ITEM_AVAILABILITY_CHANGED", "MENU_ITEM", itemId.toString(),
				Map.of("from", previous, "to", request.available()));
		return menu(item);
	}

	@PostMapping("/riders")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public RiderResponse createRider(Authentication auth, @Valid @RequestBody RiderCreate request) {
		AccountCredential credential = accountProvisioning.create(request.email(), "RIDER",
				request.password(), request.name(), request.phone());
		Rider rider = riders.save(new Rider(credential.getActor(), request.capacity(), true, true));
		audit.record(auth, "RIDER_CREATED", "RIDER", rider.getId().toString(),
				Map.of("capacity", rider.getCapacity()));
		return riderResponse(credential, rider);
	}

	@PatchMapping("/riders/{id}/active")
	@Transactional
	public RiderResponse riderActive(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody ActiveRequest request) {
		Rider rider = riders.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Rider not found"));
		boolean previous = rider.isActive();
		rider.setActive(request.active());
		if (!request.active()) rider.setAvailable(false);
		AccountCredential credential = credentials.findById(id)
				.orElseThrow(() -> new ApiNotFoundException("Rider credentials not found"));
		if (request.active() && credential.getRole().equals("RIDER_APPLICANT")) {
			credential.setRole("RIDER");
		}
		credential.setEnabled(request.active());
		audit.record(auth, "RIDER_ACTIVE_CHANGED", "RIDER", id.toString(),
				Map.of("from", previous, "to", request.active()));
		return riderResponse(credential, rider);
	}

	@GetMapping("/rider-applications")
	@Transactional(readOnly = true)
	public List<RiderApplicationReview> riderApplications() {
		return credentials.findByRoleOrderByUsername("RIDER_APPLICANT").stream()
				.map(credential -> riders.findById(credential.getId())
						.orElseThrow(() -> new IllegalStateException("Rider application profile is missing")))
				.map(rider -> new RiderApplicationReview(rider.getId(), rider.getActor().getDisplayName(),
						rider.getActor().getSubject(), rider.getActor().getPhone(), rider.getCapacity(), "PENDING"))
				.toList();
	}

	@GetMapping("/restaurants/{id}/menu")
	@Transactional(readOnly = true)
	public List<MenuResponse> getMenu(@PathVariable Long id) {
		if (!restaurants.existsById(id)) throw new ApiNotFoundException("Restaurant not found");
		return menuItems.findByRestaurantId(id).stream().map(this::menu).toList();
	}

	private MenuItem itemForRestaurant(Long restaurantId, Long itemId) {
		MenuItem item = menuItems.findById(itemId)
				.orElseThrow(() -> new ApiNotFoundException("Menu item not found"));
		if (!item.getRestaurant().getId().equals(restaurantId)) {
			throw new ApiNotFoundException("Menu item not found for this restaurant");
		}
		return item;
	}

	private BigDecimal money(BigDecimal value) {
		return value.setScale(2, java.math.RoundingMode.UNNECESSARY);
	}

	private RestaurantResponse restaurant(Restaurant restaurant) {
		return new RestaurantResponse(restaurant.getId(), restaurant.getName(), restaurant.getDescription(),
				restaurant.getAddress(), restaurant.getLatitude(), restaurant.getLongitude(), restaurant.isActive());
	}

	private MenuResponse menu(MenuItem item) {
		return new MenuResponse(item.getId(), item.getName(), item.getDescription(),
				item.getUnitPrice(), item.isAvailable());
	}
	private RiderResponse riderResponse(AccountCredential credential, Rider rider) {
		ActorIdentity actor = credential.getActor();
		return new RiderResponse(actor.getId(), rider.getId(), actor.getDisplayName(),
				credential.getUsername(), actor.getPhone(), rider.getCapacity(), rider.isActive());
	}

	public record RestaurantRequest(
			String subject,
			@NotBlank @Size(max = 200) String name,
			@Size(max = 2000) String description,
			@Size(max = 500) String address,
			@NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
			@NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude) {}
	public record RestaurantResponse(Long id, String name, String description, String address,
			BigDecimal latitude, BigDecimal longitude, boolean active) {}
	public record RestaurantApplicationReview(Long id, String name, String description, String address,
			BigDecimal latitude, BigDecimal longitude, String ownerName, String ownerEmail, String ownerPhone,
			String status) {}
	public record RiderApplicationReview(Long id, String name, String email, String phone, int capacity,
			String status) {}
	public record ActiveRequest(@NotNull Boolean active) {}
	public record MenuRequest(@NotBlank @Size(max = 200) String name,
			@Size(max = 2000) String description,
			@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
			@NotNull Boolean available) {}
	public record MenuUpdateRequest(@NotBlank @Size(max = 200) String name,
			@Size(max = 2000) String description,
			@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
			@NotNull Boolean available) {}
	public record AvailabilityRequest(@NotNull Boolean available) {}
	public record MenuResponse(Long id, String name, String description, BigDecimal unitPrice, boolean available) {}
	public record RiderCreate(@NotBlank @Size(max = 200) String name,
			@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 12, max = 200) String password,
			@NotBlank @Size(min = 7, max = 40) String phone,
			@jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(50) int capacity) {}
	public record RiderResponse(Long userId, Long riderId, String name, String email,
			String phone, int capacity, boolean active) {}
}
