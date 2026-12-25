package com.tomato.restaurant;

import java.util.List;

import com.tomato.menu.MenuManagementService;
import com.tomato.menu.dto.MenuDtos.MenuAvailabilityRequest;
import com.tomato.menu.dto.MenuDtos.MenuItemRequest;
import com.tomato.menu.dto.MenuDtos.MenuResponse;
import com.tomato.menu.entity.MenuItem;
import com.tomato.restaurant.entity.Restaurant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/restaurant/me")
@PreAuthorize("hasRole('RESTAURANT')")
@Tag(name = "Restaurant Menu", description = "Menu management for the authenticated restaurant owner")
@SecurityRequirement(name = "bearerAuth")
public class RestaurantMenuController {
	private final RestaurantOwnershipService ownership;
	private final MenuManagementService menuManagement;

	public RestaurantMenuController(RestaurantOwnershipService ownership, MenuManagementService menuManagement) {
		this.ownership = ownership;
		this.menuManagement = menuManagement;
	}

	@PostMapping("/menu-items")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	@Operation(summary = "Add an item to your menu",
			description = "Requires an active RESTAURANT account bearer JWT. The restaurant is resolved from the JWT subject; no restaurant ID is accepted.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":249,\"available\":true}"))))
	@ApiResponse(responseCode = "201", description = "Menu item created",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = MenuResponse.class),
					examples = @ExampleObject(value = "{\"id\":42,\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":249.00,\"available\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or is not active")
	public MenuResponse addMenuItem(Authentication authentication, @Valid @RequestBody MenuItemRequest request) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		return MenuResponse.from(menuManagement.addMenuItem(restaurant, request));
	}

	@GetMapping("/menu")
	@Transactional(readOnly = true)
	@Operation(summary = "Get your complete menu",
			description = "Returns available and unavailable items for the restaurant identified by the RESTAURANT bearer JWT.")
	@ApiResponse(responseCode = "200", description = "Menu items belonging to the authenticated restaurant",
			content = @Content(mediaType = "application/json", schema = @Schema(type = "array", implementation = MenuResponse.class),
				examples = @ExampleObject(value = "[{\"id\":42,\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":249.00,\"available\":true}]")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or is not active")
	public List<MenuResponse> getOwnMenu(Authentication authentication) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		return menuManagement.getMenu(restaurant.getId()).stream().map(MenuResponse::from).toList();
	}

	@GetMapping("/menu-items/{itemId}")
	@Operation(summary = "Get one of your menu items",
			description = "Returns an item only when it belongs to the restaurant identified by the RESTAURANT bearer JWT.")
	@ApiResponse(responseCode = "200", description = "The owned menu item",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = MenuResponse.class),
				examples = @ExampleObject(value = "{\"id\":42,\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":249.00,\"available\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or the item belongs to another restaurant")
	@ApiResponse(responseCode = "404", description = "Menu item does not exist or has been deleted")
	public MenuResponse getMenuItem(Authentication authentication, @PathVariable Long itemId) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		return MenuResponse.from(menuManagement.getMenuItem(restaurant.getId(), itemId));
	}

	@PatchMapping("/menu-items/{itemId}")
	@Transactional
	@Operation(summary = "Update one of your menu items",
			description = "The item must belong to the restaurant identified by the RESTAURANT bearer JWT.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":259,\"available\":true}"))))
	@ApiResponse(responseCode = "200", description = "Menu item updated",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = MenuResponse.class),
				examples = @ExampleObject(value = "{\"id\":42,\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":259.00,\"available\":true}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or the item belongs to another restaurant")
	@ApiResponse(responseCode = "404", description = "Menu item does not exist")
	public MenuResponse updateMenuItem(Authentication authentication, @PathVariable Long itemId,
			@Valid @RequestBody MenuItemRequest request) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		MenuItem item = menuManagement.findItemForRestaurant(restaurant.getId(), itemId);
		return MenuResponse.from(menuManagement.updateMenuItem(item, request));
	}

	@PatchMapping("/menu-items/{itemId}/availability")
	@Transactional
	@Operation(summary = "Change menu-item availability",
			description = "Set available to true or false. The item must belong to the restaurant identified by the RESTAURANT bearer JWT.",
			requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
					mediaType = "application/json", examples = @ExampleObject(value = "{\"available\":false}"))))
	@ApiResponse(responseCode = "200", description = "Availability changed",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = MenuResponse.class),
				examples = @ExampleObject(value = "{\"id\":42,\"name\":\"Paneer Butter Masala\",\"description\":\"Creamy paneer curry\",\"unitPrice\":249.00,\"available\":false}")))
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or the item belongs to another restaurant")
	@ApiResponse(responseCode = "404", description = "Menu item does not exist")
	public MenuResponse updateAvailability(Authentication authentication, @PathVariable Long itemId,
			@Valid @RequestBody MenuAvailabilityRequest request) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		MenuItem item = menuManagement.findItemForRestaurant(restaurant.getId(), itemId);
		return MenuResponse.from(menuManagement.updateAvailability(item, request.available()));
	}

	@DeleteMapping("/menu-items/{itemId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	@Operation(summary = "Delete one of your menu items",
			description = "Soft-deletes an owned item. Historical orders retain their item snapshot and database reference.")
	@ApiResponse(responseCode = "204", description = "Menu item soft-deleted")
	@ApiResponse(responseCode = "401", description = "Bearer JWT is missing or invalid")
	@ApiResponse(responseCode = "403", description = "The account lacks the RESTAURANT role or the item belongs to another restaurant")
	@ApiResponse(responseCode = "404", description = "Menu item does not exist or has already been deleted")
	public void deleteMenuItem(Authentication authentication, @PathVariable Long itemId) {
		Restaurant restaurant = ownership.requireActiveRestaurant(authentication);
		MenuItem item = menuManagement.findItemForRestaurant(restaurant.getId(), itemId);
		menuManagement.deleteMenuItem(item);
	}
}