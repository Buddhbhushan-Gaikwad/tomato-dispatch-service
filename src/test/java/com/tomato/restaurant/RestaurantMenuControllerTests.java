package com.tomato.restaurant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.entity.OrderItem;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.repository.OrderRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.user.entity.Customer;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RestaurantMenuControllerTests {
	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ActorIdentityRepository actors;

	@Autowired
	private RestaurantRepository restaurants;

	@Autowired
	private MenuItemRepository menuItems;

	@Autowired
	private OrderRepository orders;

	@Autowired
	private CustomerRepository customers;

	private Restaurant firstRestaurant;
	private Restaurant secondRestaurant;

	@BeforeEach
	void setUp() {
		firstRestaurant = createRestaurant("first-owner@example.test", "First Kitchen");
		secondRestaurant = createRestaurant("second-owner@example.test", "Second Kitchen");
		actors.save(new ActorIdentity("menu-admin@example.test"));
	}

	@Test
	void restaurantOwnerCanCreateListUpdateAndChangeAvailabilityOfOwnItems() throws Exception {
		var created = mockMvc.perform(post("/api/restaurant/me/menu-items")
				.with(jwtFor("first-owner@example.test", "RESTAURANT"))
				.contentType("application/json")
				.content("""
						{"name":"Paneer Butter Masala","description":"Creamy paneer curry","unitPrice":249,"available":true}
						"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("Paneer Butter Masala"))
			.andExpect(jsonPath("$.unitPrice").value(249.00))
			.andExpect(jsonPath("$.available").value(true))
			.andReturn();
		long itemId = ((Number) com.jayway.jsonpath.JsonPath.read(
				created.getResponse().getContentAsString(), "$.id")).longValue();
		MenuItem savedItem = menuItems.findById(itemId).orElseThrow();
		Customer customer = customers.save(new Customer(actors.save(new ActorIdentity("menu-history-customer@example.test"))));
		OrderRecord historicalOrder = new OrderRecord(customer, firstRestaurant, "Historic delivery address",
				new BigDecimal("18.500000"), new BigDecimal("73.800000"),
				new BigDecimal("249.00"), BigDecimal.ZERO, BigDecimal.ZERO);
		historicalOrder.getItems().add(new OrderItem(historicalOrder, savedItem, 1));
		orders.save(historicalOrder);

		mockMvc.perform(get("/api/restaurant/me/menu")
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].id").value(itemId));

		mockMvc.perform(get("/api/restaurant/me/menu-items/{itemId}", itemId)
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(itemId));

		mockMvc.perform(patch("/api/restaurant/me/menu-items/{itemId}", itemId)
				.with(jwtFor("first-owner@example.test", "RESTAURANT"))
				.contentType("application/json")
				.content("""
						{"name":"Paneer Masala","description":"Updated curry","unitPrice":259,"available":true}
						"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Paneer Masala"))
			.andExpect(jsonPath("$.unitPrice").value(259.00));

		mockMvc.perform(patch("/api/restaurant/me/menu-items/{itemId}/availability", itemId)
				.with(jwtFor("first-owner@example.test", "RESTAURANT"))
				.contentType("application/json")
				.content("{\"available\":false}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(false));

		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.delete("/api/restaurant/me/menu-items/{itemId}", itemId)
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/restaurant/me/menu")
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));

		mockMvc.perform(get("/api/restaurant/me/menu-items/{itemId}", itemId)
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isNotFound());

		mockMvc.perform(get("/api/restaurant/me/orders/{orderId}", historicalOrder.getId())
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].name").value("Paneer Butter Masala"))
			.andExpect(jsonPath("$.items[0].unitPrice").value(249.00));

		mockMvc.perform(get("/api/restaurants/{id}/menu", firstRestaurant.getId())
				.with(jwtFor("customer@example.test", "CUSTOMER")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void restaurantOwnerCannotSeeOrChangeAnotherRestaurantsMenuItems() throws Exception {
		MenuItem otherItem = menuItems.save(new MenuItem(secondRestaurant, "Other Restaurant Item",
				new BigDecimal("100.00"), true));

		mockMvc.perform(get("/api/restaurant/me/menu")
				.with(jwtFor("first-owner@example.test", "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));

		mockMvc.perform(patch("/api/restaurant/me/menu-items/{itemId}", otherItem.getId())
				.with(jwtFor("first-owner@example.test", "RESTAURANT"))
				.contentType("application/json")
				.content("""
						{"name":"Stolen Item","description":"Not yours","unitPrice":1,"available":true}
						"""))
			.andExpect(status().isForbidden());

		mockMvc.perform(patch("/api/restaurant/me/menu-items/{itemId}/availability", otherItem.getId())
				.with(jwtFor("first-owner@example.test", "RESTAURANT"))
				.contentType("application/json")
				.content("{\"available\":false}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void customerAndUnauthenticatedUsersCannotUseOwnerRoutes() throws Exception {
		mockMvc.perform(get("/api/restaurant/me/menu")
				.with(jwtFor("first-owner@example.test", "CUSTOMER")))
			.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/restaurant/me/menu"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void adminCanContinueManagingRestaurantMenus() throws Exception {
		var created = mockMvc.perform(post("/api/admin/restaurants/{id}/menu-items", firstRestaurant.getId())
				.with(jwtFor("menu-admin@example.test", "ADMIN"))
				.contentType("application/json")
				.content("""
						{"name":"Admin-created item","description":"Existing route","unitPrice":35,"available":true}
						"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("Admin-created item"))
			.andReturn();
		long itemId = ((Number) com.jayway.jsonpath.JsonPath.read(
				created.getResponse().getContentAsString(), "$.id")).longValue();

		mockMvc.perform(patch("/api/admin/restaurants/{id}/menu-items/{itemId}", firstRestaurant.getId(), itemId)
				.with(jwtFor("menu-admin@example.test", "ADMIN"))
				.contentType("application/json")
				.content("""
						{"name":"Admin-updated item","description":"Updated route","unitPrice":39,"available":true}
						"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Admin-updated item"));

		mockMvc.perform(patch("/api/admin/restaurants/{id}/menu-items/{itemId}/availability",
					firstRestaurant.getId(), itemId)
				.with(jwtFor("menu-admin@example.test", "ADMIN"))
				.contentType("application/json")
				.content("{\"available\":false}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(false));

		mockMvc.perform(get("/api/admin/restaurants/{id}/menu", firstRestaurant.getId())
				.with(jwtFor("menu-admin@example.test", "ADMIN")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].id").value(itemId))
			.andExpect(jsonPath("$[0].available").value(false));
	}

	@Test
	void publishesAllOwnerRoutesInOpenApi() throws Exception {
		mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/api/restaurant/me'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me'].patch").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/application-status'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/operating-status'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/operating-status'].put").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items'].post").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items/{itemId}'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items/{itemId}'].patch").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items/{itemId}'].delete").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items/{itemId}/availability'].patch").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/orders'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/orders/queue'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/orders/{orderId}'].get").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/orders/{orderId}/status'].patch").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/deactivation-request'].post").exists())
			.andExpect(jsonPath("$.paths['/api/admin/restaurant-deactivation-requests'].get").exists())
			.andExpect(jsonPath("$.paths['/api/admin/restaurant-deactivation-requests/{requestId}'].patch").exists())
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items'].post.description")
					.value(containsString("RESTAURANT")))
			.andExpect(jsonPath("$.paths['/api/restaurant/me/menu-items'].post.requestBody").exists());
	}

	private Restaurant createRestaurant(String ownerEmail, String name) {
		ActorIdentity actor = actors.save(new ActorIdentity(ownerEmail));
		return restaurants.save(new Restaurant(actor, name, true));
	}

	private org.springframework.test.web.servlet.request.RequestPostProcessor jwtFor(String subject, String role) {
		return jwt().jwt(jwt -> jwt.subject(subject).claim("roles", List.of(role)))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}
}