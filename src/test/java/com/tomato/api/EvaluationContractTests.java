package com.tomato.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import com.tomato.eval.EvaluationActorController;
import com.tomato.rider.RiderController;

class EvaluationContractTests {
	private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

	@Test
	void acceptsTheEvaluationActorsSnakeCaseCapacityAndReturnsRoleSpecificFields() throws Exception {
		var request = objectMapper.readValue("""
				{"riders":1,"restaurants":1,"customers":1,"near":{"lat":18.4,"lng":76.56},"rider_capacity":2}
				""", EvaluationActorController.ActorRequest.class);
		assertEquals(2, request.riderCapacity());

		var response = new EvaluationActorController.ActorResponse(
				List.of(new EvaluationActorController.RiderActorToken(1L, "rider-token", 2)),
				List.of(new EvaluationActorController.ActorToken(2L, "restaurant-token")),
				List.of(new EvaluationActorController.ActorToken(3L, "customer-token")));
		assertEquals("{\"riders\":[{\"id\":1,\"token\":\"rider-token\",\"capacity\":2}],"
						+ "\"restaurants\":[{\"id\":2,\"token\":\"restaurant-token\"}],"
						+ "\"customers\":[{\"id\":3,\"token\":\"customer-token\"}]}",
				objectMapper.writeValueAsString(response));
	}

	@Test
	void offerResponseUsesTheRequiredSnakeCaseIdentifiers() throws Exception {
		var offer = new RiderController.Offer("offer-6", "order-21",
				new RiderController.PickupLocation(7L, "Demo Kitchen", "Latur",
						new java.math.BigDecimal("18.4"), new java.math.BigDecimal("76.56")),
				new RiderController.DeliveryLocation("Delivery point",
						new java.math.BigDecimal("18.41"), new java.math.BigDecimal("76.57")),
				null);

		String json = objectMapper.writeValueAsString(offer);
		assertTrue(json.contains("\"offer_id\":\"offer-6\""));
		assertTrue(json.contains("\"order_id\":\"order-21\""));
	}
}
