package com.tomato.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.dispatch.DispatchWorker;
import com.tomato.dispatch.entity.RiderOffer;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentHistoryRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.RiderOfferRepository;
import com.tomato.admin.repository.AdminAuditLogRepository;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.repository.IdempotencyRecordRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.payment.repository.PaymentWebhookEventRepository;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;
import com.tomato.user.service.AccountProvisioningService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@Import(DispatchPostgresRedisIntegrationTests.TestClockConfiguration.class)
@EnabledIfEnvironmentVariable(named = "TOMATO_RUN_INTEGRATION_TESTS", matches = "true")
class DispatchPostgresRedisIntegrationTests {
	private static final String WEBHOOK_SECRET = "tomato-local-integration-only-secret";
	private static final double LAT = 18.52;
	private static final double LNG = 73.85;
	private static final double DELIVERY_LAT = 19.52;
	private static final double DELIVERY_LNG = 75.0;

	private LocalHttpClient http;
	@Autowired private AccountProvisioningService accounts;
	@Autowired private AccountCredentialRepository credentials;
	@Autowired private ActorIdentityRepository actors;
	@Autowired private CustomerRepository customers;
	@Autowired private RestaurantRepository restaurants;
	@Autowired private MenuItemRepository menuItems;
	@Autowired private RiderRepository riders;
	@Autowired private OrderRepository orders;
	@Autowired private IdempotencyRecordRepository idempotency;
	@Autowired private PaymentRepository payments;
	@Autowired private PaymentWebhookEventRepository paymentEvents;
	@Autowired private DispatchOutboxEventRepository outbox;
	@Autowired private RiderOfferRepository offers;
	@Autowired private RiderAssignmentRepository assignments;
	@Autowired private RiderAssignmentHistoryRepository assignmentHistory;
	@Autowired private DispatchExceptionRepository dispatchExceptions;
	@Autowired private AdminAuditLogRepository auditLogs;
	@Autowired private RiderLocationService locations;
	@Autowired private DispatchWorker worker;
	@Autowired private StringRedisTemplate redis;
	@Autowired private JwtDecoder jwtDecoder;
	@Autowired private ObjectMapper objectMapper;
	@Autowired private MutableClock clock;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;
	@Value("${spring.datasource.url}") private String jdbcUrl;
	@Value("${local.server.port}") private int localPort;

	private String customerEmail;
	private String outsiderEmail;
	private String adminEmail;
	private String restaurantEmail;
	private final List<String> riderEmails = new ArrayList<>();
	private final List<Long> riderIds = new ArrayList<>();
	private Long customerId;
	private Long outsiderId;
	private Long restaurantId;
	private Long menuId;
	private Long orderId;
	private String paymentEventId;

	@org.junit.jupiter.api.BeforeEach
	void initializeHttpClient() {
		cleanupInterruptedFixtures();
		http = new LocalHttpClient(objectMapper, localPort);
	}

	private void cleanupInterruptedFixtures() {
		assertLocalPostgresTarget();
		List<Long> ids = jdbc.queryForList("""
				select id from account_credential
				where created_at >= current_timestamp - interval '3 hours'
				  and username like 'it-dispatch-%@example.test'
				""", Long.class);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			for (Long id : ids) {
				java.util.Set<Long> orderIds = new java.util.HashSet<>();
				orders.findByCustomerIdOrderByCreatedAtDesc(id).forEach(order -> orderIds.add(order.getId()));
				orders.findByRestaurantIdOrderByCreatedAtDesc(id).forEach(order -> orderIds.add(order.getId()));
				orderIds.forEach(this::deleteDispatchOrder);
				for (MenuItem item : menuItems.findByRestaurantId(id)) {
					auditLogs.deleteByTargetTypeAndTargetId("MENU_ITEM", item.getId().toString());
					menuItems.deleteById(item.getId());
				}
				auditLogs.deleteByTargetTypeAndTargetId("RESTAURANT", id.toString());
				auditLogs.deleteByTargetTypeAndTargetId("RIDER", id.toString());
				if (riders.existsById(id)) {
					redis.opsForGeo().remove("tomato:riders:geo", id.toString());
					redis.delete("tomato:rider:last-seen:" + id);
					riders.deleteById(id);
				}
				if (customers.existsById(id)) customers.deleteById(id);
				if (restaurants.existsById(id)) restaurants.deleteById(id);
				auditLogs.deleteByActorId(id);
				credentials.deleteById(id);
				actors.deleteById(id);
			}
		});
	}

	@Test
	void readyOrderOffersNearestRiderExpiresRedispatchesAndRecordsOfflineException() throws Exception {
		assertLocalPostgresTarget();
		assertEquals("PONG", redis.execute((RedisCallback<String>) connection -> connection.ping()));
		clock.set(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
		String suffix = UUID.randomUUID().toString();

		customerEmail = "it-dispatch-customer-" + suffix + "@example.test";
		var registration = http.send("POST", "/api/auth/register", null,
				Map.of("username", customerEmail, "password", "LocalDispatchCustomer123!"));
		assertEquals(HttpStatus.CREATED, registration.getStatusCode());
		customerId = longValue(registration.getBody().get("id"));
		String customerToken = login(customerEmail, "LocalDispatchCustomer123!");
		assertEquals("CUSTOMER", jwtDecoder.decode(customerToken).getClaimAsStringList("roles").getFirst());
		outsiderEmail = "it-dispatch-outsider-" + suffix + "@example.test";
		var outsiderRegistration = http.send("POST", "/api/auth/register", null,
				Map.of("username", outsiderEmail, "password", "LocalDispatchCustomer123!"));
		assertEquals(HttpStatus.CREATED, outsiderRegistration.getStatusCode());
		outsiderId = longValue(outsiderRegistration.getBody().get("id"));
		String outsiderToken = login(outsiderEmail, "LocalDispatchCustomer123!");

		adminEmail = "it-dispatch-admin-" + suffix + "@example.test";
		accounts.create(adminEmail, "ADMIN", "LocalDispatchAdmin123!", "Dispatch Admin", null);
		String adminToken = login(adminEmail, "LocalDispatchAdmin123!");
		assertEquals("ADMIN", jwtDecoder.decode(adminToken).getClaimAsStringList("roles").getFirst());

		restaurantEmail = "it-dispatch-restaurant-" + suffix + "@example.test";
		AccountCredential restaurantAccount = accounts.create(restaurantEmail, "RESTAURANT",
				"LocalDispatchRestaurant123!", "Dispatch Restaurant", null);
		String restaurantToken = login(restaurantEmail, "LocalDispatchRestaurant123!");
		var createdRestaurant = http.send("POST", "/api/admin/restaurants", adminToken,
				Map.of("subject", restaurantEmail, "name", "Dispatch Test Kitchen",
						"description", "Integration test restaurant", "address", "Pune",
						"latitude", LAT, "longitude", LNG));
		assertEquals(HttpStatus.CREATED, createdRestaurant.getStatusCode());
		restaurantId = longValue(createdRestaurant.getBody().get("id"));
		var restaurantDetails = http.send("GET", "/api/restaurants/" + restaurantId, customerToken, null);
		assertEquals(HttpStatus.OK, restaurantDetails.getStatusCode());
		Map<String, Object> restaurantLocation = restaurantDetails.getBody();
		assertEquals(LAT, Double.parseDouble(String.valueOf(restaurantLocation.get("latitude"))), 0.000001);
		assertEquals(LNG, Double.parseDouble(String.valueOf(restaurantLocation.get("longitude"))), 0.000001);
		var createdMenu = post("/api/admin/restaurants/" + restaurantId + "/menu-items",
				adminToken, Map.of("name", "Integration Meal", "description", "Test meal",
						"unitPrice", new java.math.BigDecimal("100.00"), "available", true));
		assertEquals(HttpStatus.CREATED, createdMenu.getStatusCode());
		menuId = longValue(createdMenu.getBody().get("id"));
		assertTrue(auditLogs.findFiltered("MENU_ITEM_CREATED", "MENU_ITEM", menuId.toString(),
				org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements() > 0);
		assertEquals(HttpStatus.OK, http.send("GET", "/api/restaurants/" + restaurantId + "/menu",
				customerToken, null).getStatusCode());

		String riderAToken = createRider(suffix, "a", "Rider A", 18.5201, LNG);
		String riderBToken = createRider(suffix, "b", "Rider B", 18.5210, LNG);
		String riderCToken = createRider(suffix, "c", "Rider C", 18.5300, LNG);
		Long riderA = riderIds.get(0);
		Long riderB = riderIds.get(1);
		Long riderC = riderIds.get(2);
		assertEquals("RIDER", jwtDecoder.decode(riderAToken).getClaimAsStringList("roles").getFirst());
		assertTrue(locations.isFresh(riderA));
		assertEquals(18.5201, locations.current(riderA).latitude(), 0.00001);

		Map<String, Object> request = Map.of(
				"restaurant_id", restaurantId,
				"delivery_address", "Integration delivery address",
				"delivery_location", Map.of("lat", DELIVERY_LAT, "lng", DELIVERY_LNG),
				"items", List.of(Map.of("menu_item_id", menuId, "quantity", 1)));
		var created = http.send("POST", "/api/orders", customerToken, request,
				Map.of("Idempotency-Key", "it-dispatch-" + suffix));
		assertEquals(HttpStatus.CREATED, created.getStatusCode());
		orderId = longValue(created.getBody().get("id"));
		String total = String.valueOf(created.getBody().get("total"));
		var duplicateOrder = http.send("POST", "/api/orders", customerToken, request,
				Map.of("Idempotency-Key", "it-dispatch-" + suffix));
		assertEquals(HttpStatus.CREATED, duplicateOrder.getStatusCode());
		assertEquals(orderId, longValue(duplicateOrder.getBody().get("id")));

		paymentEventId = "evt_it_" + suffix;
		String webhookBody = "{\"id\":\"" + paymentEventId
				+ "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":"
				+ orderId + ",\"amount\":" + total + "}}";
		var webhook = postWebhook(webhookBody);
		assertEquals(HttpStatus.OK, webhook.getStatusCode());
		assertEquals("processed", webhook.getBody().get("outcome"));
		assertEquals("duplicate", postWebhook(webhookBody).getBody().get("outcome"));
		var paymentStatus = http.send("GET", "/api/payments/orders/" + orderId, customerToken, null);
		assertEquals(HttpStatus.OK, paymentStatus.getStatusCode());
		assertEquals("SUCCEEDED", paymentStatus.getBody().get("status"));
		assertEquals(HttpStatus.NOT_FOUND,
				http.send("GET", "/api/payments/orders/" + orderId, outsiderToken, null).getStatusCode());

		var queue = http.send("GET", "/api/orders/restaurant/queue", restaurantToken, null);
		assertEquals(HttpStatus.OK, queue.getStatusCode());
		assertTrue(((List<Map<String, Object>>) queue.parsedBody()).stream()
				.anyMatch(row -> longValue(row.get("id")) == orderId));
		assertEquals(HttpStatus.FORBIDDEN,
				http.send("GET", "/api/orders/restaurant/queue", customerToken, null).getStatusCode());
		assertEquals(HttpStatus.OK, post("/api/orders/" + orderId + "/status",
				restaurantToken, Map.of("status", "ACCEPTED")).getStatusCode());
		assertEquals(HttpStatus.OK, post("/api/orders/" + orderId + "/status",
				restaurantToken, Map.of("status", "READY")).getStatusCode());
		assertNotNull(outbox.findByOrderIdAndEventType(orderId, "DISPATCH_ORDER").orElse(null));
		assertEquals(List.of(riderA, riderB, riderC),
				locations.nearby(LAT, LNG, 20).stream()
						.map(RiderLocationService.NearbyRider::riderId).toList());
		assertTrue(locations.nearby(DELIVERY_LAT, DELIVERY_LNG, 20).isEmpty());

		worker.dispatchDueEvents();
		RiderOffer firstOffer = offers.findFirstByOrderIdAndRiderIdOrderByCreatedAtDesc(orderId, riderA)
				.orElseThrow(() -> new AssertionError("No first offer; outbox="
						+ jdbc.queryForMap("select available_at, attempt_count, last_error from dispatch_outbox_event where order_id = ?",
								orderId)));
		var riderOffers = http.send("GET", "/api/riders/" + riderA + "/offers", riderAToken, null);
		assertEquals(HttpStatus.OK, riderOffers.getStatusCode());
		List<Map<String, Object>> pendingOffers =
				(List<Map<String, Object>>) riderOffers.getBody().get("offers");
		Map<String, Object> pendingOffer = pendingOffers.stream()
				.filter(row -> String.valueOf(row.get("offer_id")).equals(firstOffer.getId().toString()))
				.findFirst().orElseThrow();
		Map<String, Object> pickupLocation = (Map<String, Object>) pendingOffer.get("pickupLocation");
		Map<String, Object> deliveryLocation = (Map<String, Object>) pendingOffer.get("deliveryLocation");
		assertEquals(restaurantId, longValue(pickupLocation.get("restaurantId")));
		assertEquals(LAT, Double.parseDouble(String.valueOf(pickupLocation.get("latitude"))), 0.000001);
		assertEquals(DELIVERY_LAT,
				Double.parseDouble(String.valueOf(deliveryLocation.get("latitude"))), 0.000001);
		assertEquals(firstOffer.getCreatedAt().plusSeconds(30), firstOffer.getExpiresAt());
		assertTrue(offers.findByRiderIdAndAcceptedAtIsNullAndExpiredAtIsNullAndRejectedAtIsNullOrderByCreatedAtDesc(riderB)
				.stream().noneMatch(offer -> offer.getOrder().getId().equals(orderId)));
		assertTrue(offers.findByRiderIdAndAcceptedAtIsNullAndExpiredAtIsNullAndRejectedAtIsNullOrderByCreatedAtDesc(riderC)
				.stream().noneMatch(offer -> offer.getOrder().getId().equals(orderId)));

		clock.advance(Duration.ofSeconds(30));
		worker.dispatchDueEvents();
		RiderOffer secondOffer = offers.findFirstByOrderIdAndRiderIdOrderByCreatedAtDesc(orderId, riderB)
				.orElseThrow(() -> new AssertionError("No second offer; outbox="
						+ jdbc.queryForMap("select available_at, attempt_count, last_error from dispatch_outbox_event where order_id = ?",
								orderId) + ", now=" + clock.instant() + ", nearby="
						+ locations.nearby(LAT, LNG, 20)));
		assertEquals(firstOffer.getExpiresAt(),
				offers.findById(firstOffer.getId()).orElseThrow().getExpiredAt());

		assertEquals(HttpStatus.OK, post("/api/riders/" + riderB + "/offers/" + secondOffer.getId() + "/accept",
				riderBToken, Map.of()).getStatusCode());
		assertEquals("READY", orders.findById(orderId).orElseThrow().getStatus().name());
		assertEquals(riderB, assignments.findByOrderId(orderId).orElseThrow().getRider().getId());
		assertEquals(1, riders.findById(riderB).orElseThrow().getActiveAssignmentCount());
		assertEquals(Boolean.TRUE, get("/api/orders/" + orderId + "/tracking", customerToken)
				.get("locationAvailable"));
		assertEquals(Boolean.TRUE, get("/api/orders/" + orderId + "/tracking", restaurantToken)
				.get("locationAvailable"));
		assertEquals(Boolean.TRUE, get("/api/orders/" + orderId + "/tracking", riderBToken)
				.get("locationAvailable"));
		assertEquals(HttpStatus.FORBIDDEN,
				http.send("GET", "/api/orders/" + orderId + "/tracking", riderAToken, null).getStatusCode());
		assertEquals(HttpStatus.FORBIDDEN,
				http.send("GET", "/api/orders/" + orderId + "/tracking", outsiderToken, null).getStatusCode());
		assertEquals(HttpStatus.NOT_FOUND, post("/api/riders/" + riderC + "/offers/" + secondOffer.getId() + "/accept",
				riderCToken, Map.of()).getStatusCode());
		assertEquals(HttpStatus.CONFLICT, post("/api/riders/" + riderB + "/offers/" + secondOffer.getId() + "/accept",
				riderBToken, Map.of()).getStatusCode());

		clock.advance(Duration.ofSeconds(30));
		postLocation(riderCToken, riderC, LAT, LNG);
		assertFalse(locations.isFresh(riderB));
		worker.dispatchDueEvents();
		assertTrue(assignments.findByOrderId(orderId).isEmpty());
		assertEquals(1, assignmentHistory.countByOrderId(orderId));
		assertEquals(0, riders.findById(riderB).orElseThrow().getActiveAssignmentCount());
		RiderOffer thirdOffer = offers.findFirstByOrderIdAndRiderIdOrderByCreatedAtDesc(orderId, riderC)
				.orElseThrow();
		assertNull(thirdOffer.getAcceptedAt());

		assertEquals(HttpStatus.OK, post("/api/riders/" + riderC + "/offers/" + thirdOffer.getId() + "/accept",
				riderCToken, Map.of()).getStatusCode());
		assertEquals("READY", orders.findById(orderId).orElseThrow().getStatus().name());
		assertEquals(HttpStatus.OK, post("/api/orders/" + orderId + "/status",
				riderCToken, Map.of("status", "PICKED_UP")).getStatusCode());
		clock.advance(Duration.ofSeconds(60));
		worker.dispatchDueEvents();
		assertEquals(riderC, assignments.findByOrderId(orderId).orElseThrow().getRider().getId());
		assertEquals("Assigned rider is offline after pickup",
				dispatchExceptions.findByOrderId(orderId).orElseThrow().getReason());

		var tracking = get("/api/orders/" + orderId + "/tracking", customerToken);
		assertEquals(Boolean.FALSE, tracking.get("locationAvailable"));
		assertEquals("Assigned rider is offline after pickup", tracking.get("dispatchIssue"));
		postLocation(riderCToken, riderC, LAT, LNG);
		assertTrue(locations.isFresh(riderC));
		assertEquals(Boolean.TRUE, get("/api/orders/" + orderId + "/tracking", customerToken)
				.get("locationAvailable"));
	}

	private String createRider(String suffix, String label, String name, double lat, double lng) {
		String email = "it-dispatch-rider-" + label + "-" + suffix + "@example.test";
		String password = "LocalDispatchRider123!";
		riderEmails.add(email);
		AccountCredential account = accounts.create(email, "RIDER", password, name, null);
		Rider rider = riders.save(new Rider(account.getActor(), 1, true, true));
		riderIds.add(rider.getId());
		String token = login(email, password);
		postLocation(token, rider.getId(), lat, lng);
		return token;
	}

	private void postLocation(String token, Long riderId, double lat, double lng) {
		var response = post("/api/riders/" + riderId + "/location", token, Map.of("lat", lat, "lng", lng));
		assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
	}

	private LocalHttpClient.Response post(
			String path, String token, Map<String, Object> body) {
		return http.send("POST", path, token, body);
	}

	private Map<String, Object> get(String path, String token) {
		return http.send("GET", path, token, null).getBody();
	}

	private String login(String username, String password) {
		var response = http.send("POST", "/api/auth/login", null,
				Map.of("username", username, "password", password));
		assertEquals(HttpStatus.OK, response.getStatusCode());
		return String.valueOf(response.getBody().get("accessToken"));
	}

	private LocalHttpClient.Response postWebhook(String body) throws Exception {
		long timestamp = Instant.now().getEpochSecond();
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
		byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
		StringBuilder hex = new StringBuilder();
		for (byte value : digest) hex.append(String.format("%02x", value));
		return http.send("POST", "/api/payments/webhook", null, body,
				Map.of("X-Signature", "t=" + timestamp + ",v1=" + hex));
	}

	private Long longValue(Object value) {
		return Long.valueOf(String.valueOf(value));
	}

	private void assertLocalPostgresTarget() {
		String database = jdbc.queryForObject("select current_database()", String.class);
		String configured = jdbcUrl.toLowerCase(java.util.Locale.ROOT);
		assertTrue(configured.startsWith("jdbc:postgresql://localhost:")
						|| configured.startsWith("jdbc:postgresql://127.0.0.1:"),
				"Integration tests only run against a local PostgreSQL instance");
		assertTrue(database.equals("tomatoTest") || database.equals("tomatoIntegrationTest"),
				"Integration tests refuse unexpected database " + database);
	}

	@AfterEach
	void deleteOnlyRecordsCreatedByThisTest() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> deleteRows());
	}

	private void deleteRows() {
		if (orderId != null) {
			deleteDispatchOrder(orderId);
		}
		if (menuId != null) {
			auditLogs.deleteByTargetTypeAndTargetId("MENU_ITEM", menuId.toString());
			menuItems.deleteById(menuId);
		}
		if (restaurantId != null) {
			auditLogs.deleteByTargetTypeAndTargetId("RESTAURANT", restaurantId.toString());
		}
		if (restaurantId != null) restaurants.deleteById(restaurantId);
		for (Long riderId : riderIds) {
			redis.opsForGeo().remove("tomato:riders:geo", riderId.toString());
			redis.delete("tomato:rider:last-seen:" + riderId);
			riders.deleteById(riderId);
		}
		if (customerId != null) customers.deleteById(customerId);
		if (outsiderId != null) customers.deleteById(outsiderId);
		for (String email : riderEmails) deleteActor(email);
		if (restaurantEmail != null) deleteActor(restaurantEmail);
		if (customerEmail != null) deleteActor(customerEmail);
		if (outsiderEmail != null) deleteActor(outsiderEmail);
		if (adminEmail != null) deleteActor(adminEmail);
		if (paymentEventId != null) paymentEvents.deleteById(paymentEventId);
	}

	private void deleteActor(String email) {
		credentials.findByUsernameIgnoreCase(email).ifPresent(account -> {
			auditLogs.deleteByActorId(account.getId());
			credentials.deleteById(account.getId());
			actors.deleteById(account.getId());
		});
	}

	private void deleteDispatchOrder(Long id) {
		dispatchExceptions.deleteByOrderId(id);
		assignmentHistory.deleteByOrderId(id);
		assignments.deleteByOrderId(id);
		offers.deleteByOrderId(id);
		outbox.deleteByOrderIdAndEventType(id, "DISPATCH_ORDER");
		payments.deleteByOrderId(id);
		paymentEvents.deleteByOrderId(id);
		idempotency.deleteByOrderId(id);
		orders.deleteById(id);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class TestClockConfiguration {
		@Bean("integrationMutableClock")
		@Primary
		MutableClock mutableClock() {
			return new MutableClock(Instant.now());
		}
	}

	static class MutableClock extends Clock {
		private final AtomicReference<Instant> current;

		MutableClock(Instant initial) {
			current = new AtomicReference<>(initial);
		}

		void set(Instant instant) {
			current.set(instant);
		}

		void advance(Duration duration) {
			current.updateAndGet(instant -> instant.plus(duration));
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("UTC");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return current.get();
		}
	}
}
