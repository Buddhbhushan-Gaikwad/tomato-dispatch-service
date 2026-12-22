package com.tomato.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.tomato.admin.repository.AdminAuditLogRepository;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.support.repository.SupportTicketMessageRepository;
import com.tomato.support.repository.SupportTicketRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;
import com.tomato.user.service.AccountProvisioningService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@TestPropertySource(properties = "tomato.eval.actors-enabled=true")
@EnabledIfEnvironmentVariable(named = "TOMATO_RUN_INTEGRATION_TESTS", matches = "true")
class LocalServicesIntegrationTests {
	private LocalHttpClient http;
	@Autowired private com.fasterxml.jackson.databind.ObjectMapper objectMapper;
	@Autowired private AccountProvisioningService accounts;
	@Autowired private AccountCredentialRepository credentials;
	@Autowired private ActorIdentityRepository actors;
	@Autowired private RiderRepository riders;
	@Autowired private RiderLocationService locations;
	@Autowired private StringRedisTemplate redis;
	@Autowired private JwtDecoder jwtDecoder;
	@Autowired private AdminAuditLogRepository auditLogs;
	@Autowired private SupportTicketRepository tickets;
	@Autowired private SupportTicketMessageRepository ticketMessages;
	@Autowired private CustomerRepository customers;
	@Autowired private RestaurantRepository restaurants;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;
	@Value("${spring.datasource.url}") private String jdbcUrl;
	@Value("${local.server.port}") private int localPort;

	private final List<String> testEmails = new ArrayList<>();
	private final List<Long> riderIds = new ArrayList<>();
	private final List<Long> customerIds = new ArrayList<>();
	private final List<Long> restaurantIds = new ArrayList<>();
	private final List<Long> ticketIds = new ArrayList<>();

	@org.junit.jupiter.api.BeforeEach
	void initializeHttpClient() {
		cleanupInterruptedFixtures();
		http = new LocalHttpClient(objectMapper, localPort);
	}

	private void cleanupInterruptedFixtures() {
		assertLocalDatabaseTarget();
		List<Long> ids = jdbc.queryForList("""
				select id from account_credential
				where created_at >= current_timestamp - interval '3 hours'
				  and (username like 'it-admin-%@example.test'
				    or username like 'it-ticket-%@example.test'
				    or username like 'restaurant-%@eval.local')
				""", Long.class);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			for (Long id : ids) {
				tickets.findByCustomerIdOrderByCreatedAtDesc(id)
						.forEach(ticket -> deleteTicket(ticket.getId()));
				auditLogs.deleteByActorId(id);
				if (riders.existsById(id)) {
					redis.opsForGeo().remove("tomato:riders:geo", id.toString());
					redis.delete("tomato:rider:last-seen:" + id);
					auditLogs.deleteByTargetTypeAndTargetId("RIDER", id.toString());
					riders.deleteById(id);
				}
				if (customers.existsById(id)) customers.deleteById(id);
				if (restaurants.existsById(id)) restaurants.deleteById(id);
				credentials.deleteById(id);
				actors.deleteById(id);
			}
		});
	}

	@Test
	void postgresRedisAndRiderOnboardingWorkThroughRealHttpAndJwt() {
		assertLocalDatabaseTarget();
		assertEquals("PONG", redis.execute((RedisCallback<String>) connection -> connection.ping()));

		String suffix = UUID.randomUUID().toString();
		String adminEmail = "it-admin-" + suffix + "@example.test";
		String adminPassword = "LocalIntegrationAdmin123!";
		testEmails.add(adminEmail);
		AccountCredential admin = accounts.create(adminEmail, "ADMIN", adminPassword, "Integration Admin", null);
		String adminToken = login(adminEmail, adminPassword);

		Map<String, Object> firstRider = createRider(adminToken,
				"it-rider-a-" + suffix + "@example.test", "Rider A");
		Map<String, Object> secondRider = createRider(adminToken,
				"it-rider-b-" + suffix + "@example.test", "Rider B");
		Long riderA = longValue(firstRider.get("riderId"));
		Long riderB = longValue(secondRider.get("riderId"));

		String riderPassword = "LocalIntegrationRider123!";
		String riderAEmail = String.valueOf(firstRider.get("email"));
		String riderToken = login(riderAEmail, riderPassword);
		assertEquals("RIDER", jwtDecoder.decode(riderToken).getClaimAsStringList("roles").getFirst());
		Map<String, Object> profile = get("/api/riders/me", riderToken);
		assertEquals(riderA, longValue(profile.get("riderId")));
		assertEquals("Rider A", profile.get("name"));

		assertEquals(HttpStatus.FORBIDDEN, getResponse("/api/riders/" + riderB, riderToken).getStatusCode());

		String customerEmail = "it-customer-" + suffix + "@example.test";
		String customerPassword = "LocalIntegrationCustomer123!";
		testEmails.add(customerEmail);
		AccountCredential customer = accounts.create(customerEmail, "CUSTOMER", customerPassword, "Customer", null);
		customerIds.add(customer.getId());
		String customerToken = login(customerEmail, customerPassword);
		assertEquals(HttpStatus.FORBIDDEN, getResponse("/api/riders/" + riderA, customerToken).getStatusCode());

		Map<String, Object> location = Map.of("lat", 18.52, "lng", 73.85);
		assertEquals(HttpStatus.NO_CONTENT, post("/api/riders/" + riderA + "/location",
				riderToken, location).getStatusCode());
		assertTrue(locations.isFresh(riderA));
		assertNotNull(locations.current(riderA));
		var invalidLocation = post("/api/riders/" + riderA + "/location", riderToken,
				Map.of("lat", 91.0, "lng", 73.85));
		assertEquals(HttpStatus.BAD_REQUEST, invalidLocation.getStatusCode());
		assertTrue(locations.isFresh(riderA));

		assertEquals(HttpStatus.OK, patch("/api/admin/riders/" + riderB + "/active",
				adminToken, Map.of("active", false)).getStatusCode());
		assertEquals(HttpStatus.UNAUTHORIZED,
				http.send("POST", "/api/auth/login", null,
						Map.of("username", secondRider.get("email"), "password", riderPassword)).getStatusCode());
		assertEquals(HttpStatus.OK, patch("/api/admin/riders/" + riderB + "/active",
				adminToken, Map.of("active", true)).getStatusCode());

		Map<String, Object> duplicate = Map.of("name", "Duplicate Rider", "email", firstRider.get("email"),
				"password", riderPassword, "phone", "9876543210", "capacity", 2);
		assertEquals(HttpStatus.CONFLICT, post("/api/admin/riders", adminToken, duplicate).getStatusCode());
		assertEquals(HttpStatus.OK, getResponse("/api/admin/audit-logs", adminToken).getStatusCode());
		assertNotNull(admin.getId());
	}

	@Test
	void restaurantAndRiderApplicationsStayPendingUntilAdminActivation() {
		assertLocalDatabaseTarget();
		String suffix = UUID.randomUUID().toString();
		String adminEmail = "it-admin-applications-" + suffix + "@example.test";
		String adminPassword = "LocalIntegrationAdmin123!";
		testEmails.add(adminEmail);
		accounts.create(adminEmail, "ADMIN", adminPassword, "Applications Admin", null);
		String adminToken = login(adminEmail, adminPassword);

		String riderEmail = "it-rider-application-" + suffix + "@example.test";
		String riderPassword = "LocalIntegrationApplicant123!";
		var riderApplication = post("/api/riders/applications", null, Map.of(
				"name", "Applicant Rider", "email", riderEmail, "password", riderPassword,
				"phone", "9876543210"));
		assertEquals(HttpStatus.CREATED, riderApplication.getStatusCode());
		Long riderId = longValue(riderApplication.getBody().get("riderId"));
		riderIds.add(riderId);
		assertEquals("PENDING", riderApplication.getBody().get("status"));
		assertEquals("RIDER_APPLICANT", credentials.findById(riderId).orElseThrow().getRole());
		assertEquals(HttpStatus.UNAUTHORIZED,
				http.send("POST", "/api/auth/login", null,
						Map.of("username", riderEmail, "password", riderPassword)).getStatusCode());
		var pendingRiders = getResponse("/api/admin/rider-applications", adminToken);
		assertEquals(HttpStatus.OK, pendingRiders.getStatusCode());
		assertTrue(((List<Map<String, Object>>) pendingRiders.parsedBody()).stream()
				.anyMatch(row -> longValue(row.get("id")).equals(riderId)), pendingRiders.rawBody());
		assertEquals(HttpStatus.OK, patch("/api/admin/riders/" + riderId + "/active",
				adminToken, Map.of("active", true)).getStatusCode());
		String riderToken = login(riderEmail, riderPassword);
		assertEquals(riderId, longValue(get("/api/riders/me", riderToken).get("riderId")));

		String restaurantEmail = "it-restaurant-application-" + suffix + "@example.test";
		String restaurantPassword = "LocalIntegrationApplicant123!";
		var restaurantApplication = post("/api/restaurants/applications", null, Map.of(
				"email", restaurantEmail, "password", restaurantPassword,
				"ownerName", "Applicant Owner", "phone", "9876543211",
				"name", "Applicant Kitchen", "description", "Application test",
				"address", "Latur", "latitude", 18.4088, "longitude", 76.5604));
		assertEquals(HttpStatus.CREATED, restaurantApplication.getStatusCode());
		Long restaurantId = longValue(restaurantApplication.getBody().get("restaurantId"));
		restaurantIds.add(restaurantId);
		assertEquals("PENDING", restaurantApplication.getBody().get("status"));
		assertEquals(HttpStatus.UNAUTHORIZED,
				http.send("POST", "/api/auth/login", null,
						Map.of("username", restaurantEmail, "password", restaurantPassword)).getStatusCode());
		var pendingRestaurants = getResponse("/api/admin/restaurant-applications", adminToken);
		assertEquals(HttpStatus.OK, pendingRestaurants.getStatusCode());
		assertTrue(((List<Map<String, Object>>) pendingRestaurants.parsedBody()).stream()
				.anyMatch(row -> longValue(row.get("id")).equals(restaurantId)));
		assertEquals(HttpStatus.OK, patch("/api/admin/restaurants/" + restaurantId + "/active",
				adminToken, Map.of("active", true)).getStatusCode());
		String restaurantToken = login(restaurantEmail, restaurantPassword);
		assertEquals(HttpStatus.OK, getResponse("/api/orders/restaurant/queue", restaurantToken).getStatusCode());
	}

	@Test
	void evalActorsAndSupportAssignmentArePersistentAndRoleScoped() {
		assertLocalDatabaseTarget();
		String suffix = UUID.randomUUID().toString();
		String adminEmail = "it-admin-support-" + suffix + "@example.test";
		String adminPassword = "LocalIntegrationAdmin123!";
		testEmails.add(adminEmail);
		accounts.create(adminEmail, "ADMIN", adminPassword, "Integration Admin", null);
		String adminToken = login(adminEmail, adminPassword);

		var evalResponse = post("/api/eval/actors", null, Map.of(
				"riders", 1, "restaurants", 1, "customers", 1,
				"near", Map.of("lat", 18.52, "lng", 73.85), "rider_capacity", 2));
		assertEquals(HttpStatus.CREATED, evalResponse.getStatusCode());
		List<Map<String, Object>> evalRiders = (List<Map<String, Object>>) evalResponse.getBody().get("riders");
		List<Map<String, Object>> evalRestaurants = (List<Map<String, Object>>) evalResponse.getBody().get("restaurants");
		List<Map<String, Object>> evalCustomers = (List<Map<String, Object>>) evalResponse.getBody().get("customers");
		Long evalRiderId = longValue(evalRiders.getFirst().get("id"));
		riderIds.add(evalRiderId);
		restaurantIds.add(longValue(evalRestaurants.getFirst().get("id")));
		customerIds.add(longValue(evalCustomers.getFirst().get("id")));
		String evalRiderToken = String.valueOf(evalRiders.getFirst().get("token"));
		String evalCustomerToken = String.valueOf(evalCustomers.getFirst().get("token"));
		assertEquals("RIDER", jwtDecoder.decode(evalRiderToken).getClaimAsStringList("roles").getFirst());
		assertEquals(evalRiderId, longValue(get("/api/riders/me", evalRiderToken).get("riderId")));
		assertEquals(HttpStatus.OK, getResponse("/api/restaurants", evalCustomerToken).getStatusCode());

		String customerEmail = "it-ticket-customer-" + suffix + "@example.test";
		var registered = http.send("POST", "/api/auth/register", null,
				Map.of("username", customerEmail, "password", "LocalIntegrationCustomer123!"));
		assertEquals(HttpStatus.CREATED.value(), registered.status());
		Long registeredCustomerId = longValue(registered.body().get("id"));
		customerIds.add(registeredCustomerId);
		String customerToken = login(customerEmail, "LocalIntegrationCustomer123!");

		String supportEmail = "it-ticket-agent-" + suffix + "@example.test";
		String supportPassword = "LocalIntegrationSupport123!";
		testEmails.add(supportEmail);
		AccountCredential support = accounts.create(supportEmail, "SUPPORT_AGENT",
				supportPassword, "Integration Agent", null);
		String supportToken = login(supportEmail, supportPassword);
		var ticketResponse = post("/api/support/tickets", customerToken, Map.of(
				"subject", "Delivery issue", "description", "Order has not arrived."));
		assertEquals(HttpStatus.CREATED, ticketResponse.getStatusCode());
		Long ticketId = longValue(ticketResponse.getBody().get("id"));
		ticketIds.add(ticketId);
		assertEquals(HttpStatus.OK, getResponse("/api/support/tickets/" + ticketId, customerToken).getStatusCode());
		var customerTicketList = getResponse("/api/support/tickets", customerToken);
		assertEquals(HttpStatus.OK, customerTicketList.getStatusCode());
		assertTrue(((List<Map<String, Object>>) customerTicketList.parsedBody()).stream()
				.anyMatch(row -> longValue(row.get("id")) == ticketId));

		assertEquals(HttpStatus.FORBIDDEN,
				getResponse("/api/admin/audit-logs", customerToken).getStatusCode());
		assertEquals(HttpStatus.FORBIDDEN,
				getResponse("/api/admin/audit-logs", supportToken).getStatusCode());
		assertEquals(HttpStatus.OK, getResponse("/api/admin/support/agents", adminToken).getStatusCode());

		var secondTicket = post("/api/support/tickets", customerToken, Map.of(
				"subject", "Separate account question", "description", "A different issue."));
		assertEquals(HttpStatus.CREATED, secondTicket.getStatusCode());
		Long secondTicketId = longValue(secondTicket.getBody().get("id"));
		ticketIds.add(secondTicketId);
		assertEquals(HttpStatus.NOT_FOUND,
				getResponse("/api/support/tickets/" + ticketId, evalCustomerToken).getStatusCode());

		var assignment = patch("/api/admin/support/tickets/" + ticketId + "/assign",
				adminToken, Map.of("supportAgentId", support.getId()));
		assertEquals(HttpStatus.OK, assignment.getStatusCode());
		assertEquals(ticketId, longValue(assignment.getBody().get("ticketId")));
		assertEquals(HttpStatus.OK,
				getResponse("/api/support/tickets/" + ticketId, supportToken).getStatusCode());
		var assignedAgentTickets = getResponse("/api/support/tickets", supportToken);
		assertEquals(HttpStatus.OK, assignedAgentTickets.getStatusCode());
		assertTrue(((List<Map<String, Object>>) assignedAgentTickets.parsedBody()).stream()
				.anyMatch(row -> longValue(row.get("id")) == ticketId));
		assertEquals(HttpStatus.NOT_FOUND,
				getResponse("/api/support/tickets/" + secondTicketId, supportToken).getStatusCode());
		assertEquals(HttpStatus.FORBIDDEN,
				getResponse("/api/support/tickets/" + ticketId, evalRiderToken).getStatusCode());
		assertEquals(HttpStatus.CREATED, post("/api/support/tickets/" + ticketId + "/messages",
				supportToken, Map.of("content", "We are checking your delivery.",
						"internalNote", false)).getStatusCode());
		var escalation = post("/api/support/tickets/" + ticketId + "/escalate",
				customerToken, Map.of("reason", "Delivery is significantly delayed."));
		assertEquals(HttpStatus.OK, escalation.getStatusCode());
		assertEquals("ESCALATED", tickets.findById(ticketId).orElseThrow().getStatus().name());
		assertEquals(HttpStatus.OK, patch("/api/support/tickets/" + ticketId + "/status",
				supportToken, Map.of("status", "RESOLVED")).getStatusCode());
		assertTrue(auditLogs.findFiltered("SUPPORT_TICKET_ASSIGNED", "SUPPORT_TICKET",
				ticketId.toString(), org.springframework.data.domain.PageRequest.of(0, 10))
				.getTotalElements() >= 1);
		assertTrue(auditLogs.findFiltered("SUPPORT_TICKET_ESCALATED", "SUPPORT_TICKET",
				ticketId.toString(), org.springframework.data.domain.PageRequest.of(0, 10))
				.getTotalElements() >= 1);
		assertEquals(HttpStatus.OK, getResponse("/api/admin/audit-logs?page=0&size=10", adminToken).getStatusCode());
	}

	private Map<String, Object> createRider(String adminToken, String email, String name) {
		String password = "LocalIntegrationRider123!";
		testEmails.add(email);
		Map<String, Object> body = Map.of("name", name, "email", email, "password", password,
				"phone", "9876543210", "capacity", 2);
		var response = post("/api/admin/riders", adminToken, body);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		Map<String, Object> result = response.getBody();
		assertNotNull(result);
		riderIds.add(longValue(result.get("riderId")));
		return result;
	}

	private String login(String username, String password) {
		var response = http.send("POST", "/api/auth/login", null,
				Map.of("username", username, "password", password));
		assertEquals(HttpStatus.OK.value(), response.status());
		assertNotNull(response.body());
		return String.valueOf(response.body().get("accessToken"));
	}

	private Map<String, Object> get(String path, String token) {
		return getResponse(path, token).getBody();
	}

	private LocalHttpClient.Response getResponse(String path, String token) {
		return http.send("GET", path, token, null);
	}

	private LocalHttpClient.Response post(
			String path, String token, Map<String, Object> body) {
		return http.send("POST", path, token, body);
	}

	private LocalHttpClient.Response patch(
			String path, String token, Map<String, Object> body) {
		return http.send("PATCH", path, token, body);
	}

	private Long longValue(Object value) {
		return Long.valueOf(String.valueOf(value));
	}

	private void assertLocalDatabaseTarget() {
		String database = jdbc.queryForObject("select current_database()", String.class);
		String hostAndDb = jdbcUrl.toLowerCase(java.util.Locale.ROOT);
		assertTrue(hostAndDb.startsWith("jdbc:postgresql://localhost:")
						|| hostAndDb.startsWith("jdbc:postgresql://127.0.0.1:"),
				"Integration tests only run against a local PostgreSQL instance");
		assertTrue(database.equals("tomatoTest") || database.equals("tomatoIntegrationTest"),
				"Integration tests refuse unexpected database " + database);
	}

	@AfterEach
	void cleanOnlyCreatedRows() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> cleanRows());
	}

	private void cleanRows() {
		for (Long ticketId : ticketIds) {
			deleteTicket(ticketId);
		}
		for (Long customerId : customerIds) {
			tickets.findByCustomerIdOrderByCreatedAtDesc(customerId)
					.forEach(ticket -> deleteTicket(ticket.getId()));
		}
		for (Long riderId : riderIds) {
			redis.opsForGeo().remove("tomato:riders:geo", riderId.toString());
			redis.delete("tomato:rider:last-seen:" + riderId);
			auditLogs.deleteByTargetTypeAndTargetId("RIDER", riderId.toString());
			riders.deleteById(riderId);
			credentials.deleteById(riderId);
			actors.deleteById(riderId);
		}
		for (Long customerId : customerIds) {
			customers.deleteById(customerId);
			credentials.deleteById(customerId);
			actors.deleteById(customerId);
		}
		for (Long restaurantId : restaurantIds) {
			restaurants.deleteById(restaurantId);
			credentials.deleteById(restaurantId);
			actors.deleteById(restaurantId);
		}

		for (String email : testEmails) {
			credentials.findByUsernameIgnoreCase(email).ifPresent(account -> {
				Long id = account.getId();
				auditLogs.deleteByActorId(id);
				credentials.deleteById(id);
				actors.deleteById(id);
			});
		}
	}

	private void deleteTicket(Long ticketId) {
		auditLogs.deleteByTargetTypeAndTargetId("SUPPORT_TICKET", ticketId.toString());
		ticketMessages.deleteByTicketId(ticketId);
		tickets.deleteById(ticketId);
	}
}
