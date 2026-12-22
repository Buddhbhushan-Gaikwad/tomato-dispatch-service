package com.tomato.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.ai.facade.CustomerSupportFacade;
import com.tomato.ai.facade.CustomerSupportFacade.CustomerOrderContext;
import com.tomato.ai.facade.DelayReasonClassifier.DelayClassification;
import com.tomato.ai.facade.CustomerSupportFacade.DeliveryLocation;
import com.tomato.ai.facade.CustomerSupportFacade.PaymentContext;
import com.tomato.ai.facade.CustomerSupportFacade.PickupLocation;
import com.tomato.ai.facade.CustomerSupportFacade.RiderContext;
import com.tomato.ai.provider.AiProvider;
import com.tomato.ai.repository.AiInteractionLogRepository;
import com.tomato.support.entity.Conversation;

class AiSupportControllerTests {
	@Test
	void suppliesVerifiedOrderAndLiveRiderContextToTheProvider() {
		CustomerSupportFacade facade = mock(CustomerSupportFacade.class);
		AiProvider provider = mock(AiProvider.class);
		AiInteractionLogRepository logs = mock(AiInteractionLogRepository.class);
		Conversation conversation = mock(Conversation.class);
		var auth = new UsernamePasswordAuthenticationToken("customer@example.test", "",
				List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
		when(facade.getOrderContext(auth, 21L)).thenReturn(new CustomerOrderContext(
				21L, "PICKED_UP", new BigDecimal("360.00"), List.of(),
				new PickupLocation("Demo Kitchen", "Pickup address",
						new BigDecimal("18.400000"), new BigDecimal("76.560000")),
				new DeliveryLocation("Delivery address",
						new BigDecimal("18.412000"), new BigDecimal("76.560000")),
				new PaymentContext("SUCCEEDED", new BigDecimal("360.00"), "INR", null),
				new RiderContext(12L, "Ravi", true, 18.405, 76.56, null),
				0.56, 0.78, "STRAIGHT_LINE_APPROXIMATION", 1.02, 4,
				"ESTIMATED", new DelayClassification("IN_TRANSIT", "Order is in transit."), null));
		when(facade.createConversation(auth, "Where is my order?")).thenReturn(conversation);
		when(conversation.getId()).thenReturn(14L);
		when(provider.providerName()).thenReturn("gemini");
		when(provider.chat(anyString(), eq("Where is my order?"))).thenReturn("The rider is near the pickup.");

		AiSupportController controller = new AiSupportController(
				facade, provider, logs, new ObjectMapper(), "gemini-2.5-flash");
		var response = controller.chat(auth,
				new AiSupportController.AiRequest("Where is my order?", 21L));

		ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
		verify(provider).chat(prompt.capture(), eq("Where is my order?"));
		assertTrue(prompt.getValue().contains("\"payment\":{\"status\":\"SUCCEEDED\""));
		assertTrue(prompt.getValue().contains("\"riderId\":12"));
		assertTrue(prompt.getValue().contains("\"latitude\":18.405"));
		assertTrue(prompt.getValue().contains("\"straightLineKmToDelivery\":0.78"));
		assertTrue(prompt.getValue().contains("\"etaMinutes\":4"));
		assertEquals("The rider is near the pickup.", response.reply());
		assertEquals(14L, response.conversationId());
	}
}
