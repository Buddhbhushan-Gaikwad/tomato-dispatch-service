package com.tomato.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.ai.entity.AiInteractionLog;
import com.tomato.ai.facade.CustomerSupportFacade;
import com.tomato.ai.provider.AiProvider;
import com.tomato.ai.repository.AiInteractionLogRepository;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.support.entity.Conversation;

@RestController
@RequestMapping("/api/support")
public class AiSupportController {
	private final CustomerSupportFacade facade;
	private final AiProvider provider;
	private final AiInteractionLogRepository logs;
	private final String model;

	public AiSupportController(CustomerSupportFacade facade, AiProvider provider,
			AiInteractionLogRepository logs,
			@Value("${tomato.ai.model:}") String model) {
		this.facade = facade;
		this.provider = provider;
		this.logs = logs;
		this.model = model;
	}

	@PostMapping({"/ai/chat", "/ask"})
	@PreAuthorize("hasRole('CUSTOMER')")
	public AiResponse chat(Authentication auth, @Valid @RequestBody AiRequest request) {
		Conversation conversation = facade.createConversation(auth, request.message());
		long start = System.nanoTime();
		try {
			String orderContext = request.orderId() == null
					? ""
					: verifiedOrderContext(auth, request.orderId());
			String reply = provider.chat(
					"You are Tomato customer support. Do not invent order, payment, or rider facts. "
							+ "If information is unavailable, state that clearly."
							+ orderContext,
					request.message());
			facade.addAssistantMessage(conversation.getId(), reply);
			logs.save(new AiInteractionLog(conversation, provider.providerName(), model,
					(System.nanoTime() - start) / 1_000_000, "SUCCEEDED", null));
			return new AiResponse(conversation.getId(), reply, provider.providerName());
		} catch (RuntimeException e) {
			logs.save(new AiInteractionLog(conversation, provider.providerName(), model,
					(System.nanoTime() - start) / 1_000_000, "FAILED", e.getClass().getSimpleName()));
			throw e;
		}
	}

	private String verifiedOrderContext(Authentication auth, Long orderId) {
		OrderDetailResponse order = facade.getOrder(auth, orderId);
		return "\nVerified order context: order_id=" + order.id()
				+ ", status=" + order.status() + ", total=" + order.total() + ".";
	}

	public record AiRequest(@NotBlank @Size(max = 4000) String message, Long orderId) {}
	public record AiResponse(Long conversationId, String reply, String provider) {}
}
