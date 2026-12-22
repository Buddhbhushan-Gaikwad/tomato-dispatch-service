package com.tomato.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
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
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.dispatch.entity.RiderOffer;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.DispatchOutboxEventRepository;
import com.tomato.dispatch.repository.RiderAssignmentHistoryRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.dispatch.repository.RiderOfferRepository;
import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.order.repository.IdempotencyRecordRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.payment.repository.PaymentWebhookEventRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;
import com.tomato.user.service.AccountProvisioningService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@Import({ScheduledDispatchPostgresRedisIntegrationTests.TestClockConfiguration.class,
		ScheduledDispatchPostgresRedisIntegrationTests.ScheduledWorkerConfiguration.class})
@TestPropertySource(properties = "TOMATO_DISPATCH_POLL_MS=100")
@EnabledIfEnvironmentVariable(named = "TOMATO_RUN_INTEGRATION_TESTS", matches = "true")
class ScheduledDispatchPostgresRedisIntegrationTests {
	private static final double LAT = 18.52;
	private static final double LNG = 73.85;

	@Autowired private ObjectMapper objectMapper;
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
	@Autowired private RiderLocationService locations;
	@Autowired private StringRedisTemplate redis;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;
	@Autowired private MutableClock clock;
	@Value("${spring.datasource.url}") private String jdbcUrl;
	@Value("${local.server.port}") private int localPort;
	@Value("${tomato.payment.webhook-secret}") private String webhookSecret;

	private LocalHttpClient http;
	private final List<String> testEmails = new ArrayList<>();
	private Long restaurantId;
	private Long menuId;
	private Long riderId;
	private Long orderId;
	private Long customerId;

	@org.junit.jupiter.api.BeforeEach
	void initialize() {
		http = new LocalHttpClient(objectMapper, localPort);
	}

	@Test
	void scheduledWorkerProcessesReadyOutboxEvent() throws Exception {
		assertLocalPostgresTarget();
		assertEquals("PONG", redis.execute((RedisCallback<String>) connection -> connection.ping()));
		clock.set(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
		String suffix = UUID.randomUUID().toString();

		String customerEmail = "it-dispatch-c-" + suffix + "@example.test";
		testEmails.add(customerEmail);
		var registration = http.send("POST", "/api/auth/register", null,
				Map.of("username", customerEmail, "password", "LocalScheduledCustomer123!"));
		assertEquals(HttpStatus.CREATED.value(), registration.status(), registration.rawBody());
		customerId = Long.valueOf(String.valueOf(registration.body().get("id")));
		String customerToken = login(customerEmail, "LocalScheduledCustomer123!");

		String restaurantEmail = "it-dispatch-r-" + suffix + "@example.test";
		testEmails.add(restaurantEmail);
		var restaurantAccount = accounts.create(restaurantEmail, "RESTAURANT",
				"LocalScheduledRestaurant123!", "Scheduled Restaurant", null);
		Restaurant restaurant = restaurants.save(new Restaurant(restaurantAccount.getActor(),
				"Scheduled Test Kitchen", null, null,
				new java.math.BigDecimal("18.52"), new java.math.BigDecimal("73.85"), true));
		restaurantId = restaurant.getId();
		MenuItem item = menuItems.save(new MenuItem(restaurant, "Scheduled Meal",
				new java.math.BigDecimal("100.00"), true));
		menuId = item.getId();

		String riderEmail = "it-dispatch-d-" + suffix + "@example.test";
		testEmails.add(riderEmail);
		var riderAccount = accounts.create(riderEmail, "RIDER",
				"LocalScheduledRider123!", "Scheduled Rider", null);
		riderId = riders.save(new Rider(riderAccount.getActor(), 1, true, true)).getId();
		String riderToken = login(riderEmail, "LocalScheduledRider123!");
		assertEquals(HttpStatus.NO_CONTENT, http.send("POST", "/api/riders/" + riderId + "/location",
				riderToken, Map.of("lat", LAT, "lng", LNG)).getStatusCode());
		assertTrue(locations.isFresh(riderId));

		String restaurantToken = login(restaurantEmail, "LocalScheduledRestaurant123!");
		var created = http.send("POST", "/api/orders", customerToken, Map.of(
				"restaurant_id", restaurantId,
				"delivery_address", "Scheduled integration address",
				"delivery_location", Map.of("lat", LAT, "lng", LNG),
				"items", List.of(Map.of("menu_item_id", menuId, "quantity", 1))),
				Map.of("Idempotency-Key", "it-dispatch-scheduled-" + suffix));
		assertEquals(HttpStatus.CREATED, created.getStatusCode());
		orderId = Long.valueOf(String.valueOf(created.getBody().get("id")));
		String amount = String.valueOf(created.getBody().get("total"));

		String eventId = "evt_it_scheduled_" + suffix;
		String body = "{\"id\":\"" + eventId
				+ "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":"
				+ orderId + ",\"amount\":" + amount + "}}";
		var webhook = http.send("POST", "/api/payments/webhook", null, body,
				Map.of("X-Signature", signature(body)));
		assertEquals(HttpStatus.OK, webhook.getStatusCode());
		assertEquals(HttpStatus.OK, http.send("POST", "/api/orders/" + orderId + "/status",
				restaurantToken, Map.of("status", "ACCEPTED")).getStatusCode());
		assertEquals(HttpStatus.OK, http.send("POST", "/api/orders/" + orderId + "/status",
				restaurantToken, Map.of("status", "READY")).getStatusCode());
		assertNotNull(outbox.findByOrderIdAndEventType(orderId, "DISPATCH_ORDER").orElse(null));

		Instant deadline = Instant.now().plusSeconds(10);
		RiderOffer scheduledOffer = null;
		while (Instant.now().isBefore(deadline)) {
			scheduledOffer = offers.findFirstByOrderIdAndRiderIdOrderByCreatedAtDesc(orderId, riderId).orElse(null);
			if (scheduledOffer != null) break;
			Thread.sleep(25);
		}
		if (scheduledOffer == null) fail("Scheduled DispatchWorker did not process the READY outbox event");
		assertEquals(scheduledOffer.getCreatedAt().plusSeconds(30), scheduledOffer.getExpiresAt());
	}

	private String login(String username, String password) {
		var response = http.send("POST", "/api/auth/login", null,
				Map.of("username", username, "password", password));
		assertEquals(HttpStatus.OK.value(), response.status());
		return String.valueOf(response.body().get("accessToken"));
	}

	private String signature(String body) throws Exception {
		String timestamp = Long.toString(Instant.now().getEpochSecond());
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
		byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
		StringBuilder hex = new StringBuilder();
		for (byte value : digest) hex.append(String.format("%02x", value));
		return "t=" + timestamp + ",v1=" + hex;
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
	void cleanupCreatedRows() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			if (orderId != null) {
				dispatchExceptions.deleteByOrderId(orderId);
				assignmentHistory.deleteByOrderId(orderId);
				assignments.deleteByOrderId(orderId);
				offers.deleteByOrderId(orderId);
				outbox.deleteByOrderIdAndEventType(orderId, "DISPATCH_ORDER");
				payments.deleteByOrderId(orderId);
				paymentEvents.deleteByOrderId(orderId);
				idempotency.deleteByOrderId(orderId);
				orders.deleteById(orderId);
			}
			if (menuId != null) menuItems.deleteById(menuId);
			if (restaurantId != null) restaurants.deleteById(restaurantId);
			if (riderId != null) {
				redis.opsForGeo().remove("tomato:riders:geo", riderId.toString());
				redis.delete("tomato:rider:last-seen:" + riderId);
				riders.deleteById(riderId);
			}
			if (customerId != null) customers.deleteById(customerId);
			for (String email : testEmails) {
				credentials.findByUsernameIgnoreCase(email).ifPresent(account -> {
					credentials.deleteById(account.getId());
					actors.deleteById(account.getId());
				});
			}
		});
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class TestClockConfiguration {
		@Bean
		@Primary
		MutableClock mutableClock() {
			return new MutableClock(Instant.now());
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	@EnableScheduling
	static class ScheduledWorkerConfiguration {}

	static class MutableClock extends Clock {
		private final AtomicReference<Instant> current;

		MutableClock(Instant initial) {
			current = new AtomicReference<>(initial);
		}

		void set(Instant instant) {
			current.set(instant);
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
