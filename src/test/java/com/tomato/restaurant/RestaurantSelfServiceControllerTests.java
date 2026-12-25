package com.tomato.restaurant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.entity.Payment;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RestaurantSelfServiceControllerTests {
	private static final String OWNER_EMAIL = "self-service-owner@example.test";
	private static final String OWNER_PASSWORD = "RestaurantOwnerPassword123!";
	private static final String ADMIN_EMAIL = "self-service-admin@example.test";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ActorIdentityRepository actors;

	@Autowired
	private RestaurantRepository restaurants;

	@Autowired
	private AccountCredentialRepository credentials;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private OrderRepository orders;

	@Autowired
	private MenuItemRepository menuItems;

	@Autowired
	private PaymentRepository payments;

	@Autowired
	private DispatchOutboxEventRepository outbox;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private Restaurant restaurant;
	private Restaurant otherRestaurant;
	private Customer customer;
	private MenuItem menuItem;

	@BeforeEach
	void setUp() {
		ActorIdentity owner = actors.save(new ActorIdentity(OWNER_EMAIL));
		restaurant = restaurants.save(new Restaurant(owner, "Self Service Kitchen", "Description",
				"10 Restaurant Road", new BigDecimal("18.520400"), new BigDecimal("73.856700"), true));
		credentials.save(new AccountCredential(owner, OWNER_EMAIL, passwordEncoder.encode(OWNER_PASSWORD), "RESTAURANT"));

		ActorIdentity otherOwner = actors.save(new ActorIdentity("other-self-service@example.test"));
		otherRestaurant = restaurants.save(new Restaurant(otherOwner, "Other Kitchen", true));
		ActorIdentity customerActor = actors.save(new ActorIdentity("self-service-customer@example.test"));
		customer = customers.save(new Customer(customerActor));
		menuItem = menuItems.save(new MenuItem(restaurant, "Garden Bowl", new BigDecimal("180.00"), true));
		actors.save(new ActorIdentity(ADMIN_EMAIL));
	}

	@Test
	void restaurantOwnerCanReadAndPatchOnlyPermittedProfileFields() throws Exception {
		mockMvc.perform(get("/api/restaurant/me")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Self Service Kitchen"))
			.andExpect(jsonPath("$.active").value(true));

		mockMvc.perform(patch("/api/restaurant/me")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("""
						{"name":"Updated Kitchen","description":"Updated description","address":"11 New Road","latitude":19.1,"longitude":73.9}
						"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Updated Kitchen"))
			.andExpect(jsonPath("$.address").value("11 New Road"))
			.andExpect(jsonPath("$.active").value(true));

		mockMvc.perform(get("/api/restaurant/me/application-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"));

		mockMvc.perform(get("/api/restaurant/me")
				.with(jwtFor(OWNER_EMAIL, "CUSTOMER")))
			.andExpect(status().isForbidden());
	}

	@Test
	void closingRestaurantBlocksNewOrdersWithoutCancelingExistingOrders() throws Exception {
		OrderRecord existingOrder = createOrder(restaurant);

		mockMvc.perform(put("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"acceptingOrders\":false}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(true))
			.andExpect(jsonPath("$.acceptingOrders").value(false))
			.andExpect(jsonPath("$.canAcceptOrders").value(false));

		mockMvc.perform(get("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.acceptingOrders").value(false));

		mockMvc.perform(post("/api/orders")
				.with(jwtFor("self-service-customer@example.test", "CUSTOMER"))
				.header("Idempotency-Key", "closed-shop-order")
				.contentType("application/json")
				.content(orderRequest()))
			.andExpect(status().isConflict());

		mockMvc.perform(put("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"acceptingOrders\":true}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.canAcceptOrders").value(true));

		mockMvc.perform(post("/api/orders")
				.with(jwtFor("self-service-customer@example.test", "CUSTOMER"))
				.header("Idempotency-Key", "closed-shop-order")
				.contentType("application/json")
				.content(orderRequest()))
			.andExpect(status().isCreated());

		org.junit.jupiter.api.Assertions.assertEquals(OrderStatus.PLACED, orders.findById(existingOrder.getId())
				.orElseThrow().getStatus());
	}

	@Test
	void restaurantOwnerCanListAndReadOnlyTheirOrdersAndCannotMakeArbitraryTransitions() throws Exception {
		OrderRecord ownOrder = createOrder(restaurant);
		OrderRecord otherOrder = createOrder(otherRestaurant);

		mockMvc.perform(get("/api/restaurant/me/orders")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(ownOrder.getId()));

		mockMvc.perform(get("/api/restaurant/me/orders/queue")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].id").value(ownOrder.getId()));

		mockMvc.perform(get("/api/restaurant/me/orders/{orderId}", ownOrder.getId())
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(ownOrder.getId()));

		mockMvc.perform(get("/api/restaurant/me/orders/{orderId}", otherOrder.getId())
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isNotFound());

		mockMvc.perform(patch("/api/restaurant/me/orders/{orderId}/status", otherOrder.getId())
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"status\":\"ACCEPTED\"}"))
			.andExpect(status().isForbidden());

		mockMvc.perform(patch("/api/restaurant/me/orders/{orderId}/status", ownOrder.getId())
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"status\":\"DELIVERED\"}"))
			.andExpect(status().isConflict());
	}

	@Test
	void markingOrderReadyThroughOwnerApiWritesDispatchOutboxEvent() throws Exception {
		OrderRecord ownOrder = createOrder(restaurant);
		ownOrder.setStatus(OrderStatus.ACCEPTED);
		payments.save(new Payment(ownOrder, null, ownOrder.getTotal(), "SUCCEEDED"));

		mockMvc.perform(patch("/api/restaurant/me/orders/{orderId}/status", ownOrder.getId())
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"status\":\"READY\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("READY"));

		org.junit.jupiter.api.Assertions.assertTrue(outbox
				.findByOrderIdAndEventType(ownOrder.getId(), "DISPATCH_ORDER").isPresent());
	}

	@Test
	void deactivationWaitsForOrdersAndAdminApprovalThenDisablesLogin() throws Exception {
		OrderRecord pendingOrder = createOrder(restaurant);

		var requestResult = mockMvc.perform(post("/api/restaurant/me/deactivation-request")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.pendingOrderCount").value(1))
			.andExpect(jsonPath("$.loginAccess").value("REMAINS_ENABLED_UNTIL_ADMIN_APPROVAL"))
			.andReturn();
		long requestId = ((Number) com.jayway.jsonpath.JsonPath.read(
				requestResult.getResponse().getContentAsString(), "$.id")).longValue();

		mockMvc.perform(get("/api/restaurant/me/application-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DEACTIVATION_PENDING"));

		mockMvc.perform(put("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"acceptingOrders\":true}"))
			.andExpect(status().isConflict());

		mockMvc.perform(patch("/api/admin/restaurant-deactivation-requests/{id}", requestId)
				.with(jwtFor(ADMIN_EMAIL, "ADMIN"))
				.contentType("application/json")
				.content("{\"decision\":\"APPROVED\",\"note\":\"Review attempted before order completion\"}"))
			.andExpect(status().isConflict());

		org.junit.jupiter.api.Assertions.assertEquals(OrderStatus.PLACED,
				orders.findById(pendingOrder.getId()).orElseThrow().getStatus());
		orders.findById(pendingOrder.getId()).orElseThrow().setStatus(OrderStatus.CANCELLED);

		mockMvc.perform(patch("/api/admin/restaurant-deactivation-requests/{id}", requestId)
				.with(jwtFor(ADMIN_EMAIL, "ADMIN"))
				.contentType("application/json")
				.content("{\"decision\":\"APPROVED\",\"note\":\"Orders completed\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"));

		org.junit.jupiter.api.Assertions.assertFalse(restaurants.findById(restaurant.getId()).orElseThrow().isActive());
		org.junit.jupiter.api.Assertions.assertFalse(credentials.findById(restaurant.getId()).orElseThrow().isEnabled());
		org.junit.jupiter.api.Assertions.assertTrue(restaurants.existsById(restaurant.getId()));
		org.junit.jupiter.api.Assertions.assertEquals(1, orders.findByRestaurantIdOrderByCreatedAtDesc(restaurant.getId()).size());

		mockMvc.perform(post("/api/auth/login")
				.contentType("application/json")
				.content("{\"username\":\"" + OWNER_EMAIL + "\",\"password\":\"" + OWNER_PASSWORD + "\"}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void rejectedDeactivationRestoresPriorClosedOperatingState() throws Exception {
		mockMvc.perform(put("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT"))
				.contentType("application/json")
				.content("{\"acceptingOrders\":false}"))
			.andExpect(status().isOk());

		var request = mockMvc.perform(post("/api/restaurant/me/deactivation-request")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isAccepted())
			.andReturn();
		long requestId = ((Number) com.jayway.jsonpath.JsonPath.read(
				request.getResponse().getContentAsString(), "$.id")).longValue();

		mockMvc.perform(patch("/api/admin/restaurant-deactivation-requests/{id}", requestId)
				.with(jwtFor(ADMIN_EMAIL, "ADMIN"))
				.contentType("application/json")
				.content("{\"decision\":\"REJECTED\",\"note\":\"Continue service\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"));

		mockMvc.perform(get("/api/restaurant/me/operating-status")
				.with(jwtFor(OWNER_EMAIL, "RESTAURANT")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.acceptingOrders").value(false));
	}

	private OrderRecord createOrder(Restaurant forRestaurant) {
		return orders.save(new OrderRecord(customer, forRestaurant, "22 Customer Street",
				new BigDecimal("18.500000"), new BigDecimal("73.800000"),
				new BigDecimal("180.00"), BigDecimal.ZERO, BigDecimal.ZERO));
	}

	private String orderRequest() {
		return "{\"restaurant_id\":" + restaurant.getId()
				+ ",\"delivery_address\":\"22 Customer Street\",\"delivery_location\":{\"lat\":18.5,\"lng\":73.8}"
				+ ",\"items\":[{\"menu_item_id\":" + menuItem.getId() + ",\"quantity\":1}]}";
	}

	private org.springframework.test.web.servlet.request.RequestPostProcessor jwtFor(String subject, String role) {
		return jwt().jwt(jwt -> jwt.subject(subject).claim("roles", List.of(role)))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}
}