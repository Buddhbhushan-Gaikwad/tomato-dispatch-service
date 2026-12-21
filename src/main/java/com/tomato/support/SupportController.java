package com.tomato.support;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.support.entity.Conversation;
import com.tomato.support.entity.ConversationMessage;
import com.tomato.support.entity.SupportTicket;
import com.tomato.support.entity.SupportTicketMessage;
import com.tomato.support.entity.SupportTicketStatus;
import com.tomato.support.repository.ConversationRepository;
import com.tomato.support.repository.SupportTicketMessageRepository;
import com.tomato.support.repository.SupportTicketRepository;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;

@RestController
@RequestMapping("/api/support")
public class SupportController {
	private final ConversationRepository conversations;
	private final SupportTicketRepository tickets;
	private final SupportTicketMessageRepository ticketMessages;
	private final CustomerRepository customers;
	private final ActorIdentityRepository actors;
	private final com.tomato.admin.AdminAuditService audit;

	public SupportController(ConversationRepository conversations, SupportTicketRepository tickets,
			SupportTicketMessageRepository ticketMessages, CustomerRepository customers,
			ActorIdentityRepository actors, com.tomato.admin.AdminAuditService audit) {
		this.conversations = conversations;
		this.tickets = tickets;
		this.ticketMessages = ticketMessages;
		this.customers = customers;
		this.actors = actors;
		this.audit = audit;
	}

	@PostMapping("/conversations")
	@org.springframework.security.access.prepost.PreAuthorize("hasRole('CUSTOMER')")
	@Transactional
	public ConversationResponse createConversation(Authentication auth,
			@Valid @RequestBody ConversationCreate request) {
		var customer = customer(auth);
		Conversation conversation = new Conversation(customer, request.title());
		conversation.addMessage(new ConversationMessage("CUSTOMER", request.message()));
		return conversation(conversations.save(conversation), true);
	}

	@GetMapping("/conversations")
	public List<ConversationResponse> listConversations(Authentication auth) {
		if (isStaff(auth)) {
			return conversations.findAll().stream().map(c -> conversation(c, false)).toList();
		}
		var customer = customer(auth);
		return conversations.findByCustomerIdOrderByCreatedAtDesc(customer.getId()).stream()
				.map(c -> conversation(c, true)).toList();
	}

	@GetMapping("/conversations/{id}")
	public ConversationResponse getConversation(Authentication auth, @PathVariable Long id) {
		Conversation conversation = conversationFor(auth, id);
		return conversation(conversation, isOwner(auth, conversation.getCustomer().getId()));
	}

	@PostMapping("/conversations/{id}/messages")
	@org.springframework.security.access.prepost.PreAuthorize("hasRole('CUSTOMER')")
	@Transactional
	public MessageResponse addConversationMessage(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody MessageRequest request) {
		Conversation conversation = conversationFor(auth, id);
		conversation.addMessage(new ConversationMessage("CUSTOMER", request.content()));
		Conversation saved = conversations.save(conversation);
		var message = saved.getMessages().getLast();
		return new MessageResponse(message.getId(), message.getSenderType(), message.getContent(), message.getCreatedAt());
	}

	@GetMapping("/conversations/{id}/messages")
	public List<MessageResponse> conversationMessages(Authentication auth, @PathVariable Long id) {
		Conversation conversation = conversationFor(auth, id);
		boolean owner = isOwner(auth, conversation.getCustomer().getId());
		return conversation.getMessages().stream()
				.filter(m -> owner || !"INTERNAL".equals(m.getSenderType()))
				.map(m -> new MessageResponse(m.getId(), m.getSenderType(), m.getContent(), m.getCreatedAt()))
				.toList();
	}

	@PostMapping("/tickets")
	@ResponseStatus(org.springframework.http.HttpStatus.CREATED)
	@org.springframework.security.access.prepost.PreAuthorize("hasRole('CUSTOMER')")
	@Transactional
	public TicketResponse createTicket(Authentication auth, @Valid @RequestBody TicketCreate request) {
		var customer = customer(auth);
		Conversation conversation = null;
		if (request.conversationId() != null) {
			conversation = conversations.findByIdAndCustomerId(request.conversationId(), customer.getId())
					.orElseThrow(() -> new ApiNotFoundException("Conversation not found"));
		}
		return ticket(tickets.save(new SupportTicket(customer, conversation, request.subject(),
				request.description())));
	}

	@GetMapping("/tickets")
	public List<TicketResponse> listTickets(Authentication auth) {
		if (has(auth, "ROLE_ADMIN")) return tickets.findAllByOrderByCreatedAtDesc().stream().map(this::ticket).toList();
		if (has(auth, "ROLE_SUPPORT_AGENT")) {
			ActorIdentity agent = actor(auth);
			return tickets.findByAssignedAgentIdOrderByCreatedAtDesc(agent.getId()).stream()
					.map(this::ticket).toList();
		}
		var customer = customer(auth);
		return tickets.findByCustomerIdOrderByCreatedAtDesc(customer.getId()).stream()
				.map(this::ticket).toList();
	}

	@GetMapping("/tickets/{id}")
	public TicketResponse getTicket(Authentication auth, @PathVariable Long id) {
		return ticket(ticketFor(auth, id));
	}

	@PostMapping("/tickets/{id}/messages")
	@ResponseStatus(org.springframework.http.HttpStatus.CREATED)
	@Transactional
	public TicketMessageResponse addTicketMessage(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody TicketMessageRequest request) {
		SupportTicket ticket = ticketFor(auth, id);
		boolean staff = isStaff(auth);
		if (request.internalNote() && !staff) throw new AccessDeniedException("Only support staff can add internal notes");
		ActorIdentity sender = actor(auth);
		SupportTicketMessage saved = ticketMessages.save(new SupportTicketMessage(
				ticket, sender, request.content(), staff && request.internalNote()));
		return ticketMessage(saved);
	}

	@GetMapping("/tickets/{id}/messages")
	public List<TicketMessageResponse> ticketMessages(Authentication auth, @PathVariable Long id) {
		SupportTicket ticket = ticketFor(auth, id);
		return ticketMessages.findByTicketIdOrderByCreatedAtAsc(id).stream()
				.filter(message -> isStaff(auth) || !message.isInternalNote())
				.map(this::ticketMessage).toList();
	}

	@PostMapping("/tickets/{id}/escalate")
	@Transactional
	public TicketResponse escalate(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody EscalationRequest request) {
		SupportTicket ticket = ticketFor(auth, id);
		SupportTicketStatus previous = ticket.getStatus();
		ActorIdentity actor = actor(auth);
		ticket.escalate(request.reason(), actor);
		audit.record(auth, "SUPPORT_TICKET_ESCALATED", "SUPPORT_TICKET", id.toString(),
				java.util.Map.of("from", previous.name(), "reason", request.reason()));
		return ticket(tickets.save(ticket));
	}

	@PatchMapping("/tickets/{id}/status")
	@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('SUPPORT_AGENT','ADMIN')")
	@Transactional
	public TicketResponse status(Authentication auth, @PathVariable Long id,
			@Valid @RequestBody TicketStatusRequest request) {
		SupportTicket ticket = ticketFor(auth, id);
		SupportTicketStatus target;
		try {
			target = SupportTicketStatus.valueOf(request.status());
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("Invalid support ticket status");
		}
		SupportTicketStatus previous = ticket.getStatus();
		ticket.transition(target);
		if (has(auth, "ROLE_ADMIN")) {
			audit.record(auth, "SUPPORT_TICKET_STATUS_CHANGED", "SUPPORT_TICKET", id.toString(),
					java.util.Map.of("from", previous.name(), "to", target.name()));
		}
		return ticket(tickets.save(ticket));
	}

	@PostMapping("/tickets/{id}/resolve")
	@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('SUPPORT_AGENT','ADMIN')")
	@Transactional
	public TicketResponse resolve(Authentication auth, @PathVariable Long id) {
		SupportTicket ticket = ticketFor(auth, id);
		SupportTicketStatus previous = ticket.getStatus();
		ticket.transition(SupportTicketStatus.RESOLVED);
		if (has(auth, "ROLE_ADMIN")) {
			audit.record(auth, "SUPPORT_TICKET_RESOLVED", "SUPPORT_TICKET", id.toString(),
					java.util.Map.of("from", previous.name(), "to", "RESOLVED"));
		}
		return ticket(tickets.save(ticket));
	}

	private Conversation conversationFor(Authentication auth, Long id) {
		if (isStaff(auth)) {
			return conversations.findById(id).orElseThrow(() -> new ApiNotFoundException("Conversation not found"));
		}
		var customer = customer(auth);
		return conversations.findByIdAndCustomerId(id, customer.getId())
				.orElseThrow(() -> new ApiNotFoundException("Conversation not found"));
	}

	private SupportTicket ticketFor(Authentication auth, Long id) {
		if (has(auth, "ROLE_ADMIN")) {
			return tickets.findById(id).orElseThrow(() -> new ApiNotFoundException("Ticket not found"));
		}
		if (has(auth, "ROLE_SUPPORT_AGENT")) {
			ActorIdentity agent = actor(auth);
			return tickets.findByIdAndAssignedAgentId(id, agent.getId())
					.orElseThrow(() -> new ApiNotFoundException("Ticket not found"));
		}
		var customer = customer(auth);
		return tickets.findByIdAndCustomerId(id, customer.getId())
				.orElseThrow(() -> new ApiNotFoundException("Ticket not found"));
	}

	private com.tomato.user.entity.Customer customer(Authentication auth) {
		if (!has(auth, "ROLE_CUSTOMER")) throw new AccessDeniedException("Customer role required");
		return customers.findByActor_Subject(subject(auth))
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
	}

	private boolean isOwner(Authentication auth, Long customerId) {
		return has(auth, "ROLE_CUSTOMER") && customers.findByActor_Subject(subject(auth))
				.map(customer -> customer.getId().equals(customerId)).orElse(false);
	}

	private boolean isStaff(Authentication auth) {
		return has(auth, "ROLE_SUPPORT_AGENT") || has(auth, "ROLE_ADMIN");
	}

	private ActorIdentity actor(Authentication auth) {
		return actors.findBySubject(subject(auth))
				.orElseThrow(() -> new ApiNotFoundException("Authenticated actor not found"));
	}

	private boolean has(Authentication auth, String authority) {
		return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(authority::equals);
	}

	private String subject(Authentication auth) {
		return auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
	}

	private ConversationResponse conversation(Conversation c, boolean showInternal) {
		List<MessageResponse> messages = c.getMessages().stream()
				.filter(m -> showInternal || !"INTERNAL".equals(m.getSenderType()))
				.map(m -> new MessageResponse(m.getId(), m.getSenderType(), m.getContent(), m.getCreatedAt()))
				.toList();
		return new ConversationResponse(c.getId(), c.getTitle(), c.getStatus(), messages);
	}

	private TicketResponse ticket(SupportTicket t) {
		return new TicketResponse(t.getId(), t.getSubject(), t.getDescription(),
				t.getStatus().name(), t.getPriority(), t.getCreatedAt());
	}

	private TicketMessageResponse ticketMessage(SupportTicketMessage m) {
		return new TicketMessageResponse(m.getId(), m.getSenderSubject(), m.getContent(),
				m.isInternalNote(), m.getCreatedAt());
	}

	public record ConversationCreate(@NotBlank @Size(max = 200) String title,
			@NotBlank @Size(max = 4000) String message) {}
	public record ConversationResponse(Long id, String title, String status, List<MessageResponse> messages) {}
	public record MessageRequest(@NotBlank @Size(max = 4000) String content) {}
	public record MessageResponse(Long id, String senderType, String content, Instant createdAt) {}
	public record TicketCreate(@NotBlank @Size(max = 200) String subject,
			@NotBlank @Size(max = 4000) String description, Long conversationId) {}
	public record TicketResponse(Long id, String subject, String description, String status,
			String priority, Instant createdAt) {}
	public record TicketMessageRequest(@NotBlank @Size(max = 4000) String content, boolean internalNote) {}
	public record TicketMessageResponse(Long id, String sender, String content, boolean internalNote, Instant createdAt) {}
	public record EscalationRequest(@NotBlank @Size(max = 1000) String reason) {}
	public record TicketStatusRequest(@NotBlank String status) {}
}
