package com.tomato.ai.facade;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.OrderService;
import com.tomato.support.entity.Conversation;
import com.tomato.support.entity.ConversationMessage;
import com.tomato.support.repository.ConversationRepository;
import com.tomato.user.repository.CustomerRepository;

@Component
public class CustomerSupportFacade {
	private final CustomerRepository customers;
	private final ConversationRepository conversations;
	private final OrderService orders;

	public CustomerSupportFacade(CustomerRepository customers,
			ConversationRepository conversations, OrderService orders) {
		this.customers = customers;
		this.conversations = conversations;
		this.orders = orders;
	}

	@Transactional
	public Conversation createConversation(Authentication auth, String message) {
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		var customer = customers.findByActor_Subject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
		Conversation conversation = new Conversation(customer, "AI support");
		conversation.addMessage(new ConversationMessage("CUSTOMER", message));
		return conversations.save(conversation);
	}

	@Transactional
	public void addAssistantMessage(Long conversationId, String content) {
		Conversation conversation = conversations.findById(conversationId)
				.orElseThrow(() -> new ApiNotFoundException("Conversation not found"));
		conversation.addMessage(new ConversationMessage("ASSISTANT", content));
	}

	public OrderDetailResponse getOrder(Authentication auth, Long orderId) {
		return orders.get(auth, orderId);
	}
}
