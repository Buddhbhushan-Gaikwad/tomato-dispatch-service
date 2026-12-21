package com.tomato.support.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.entity.Customer;
import com.tomato.common.exception.ConflictException;
import jakarta.persistence.*;

@Entity
@Table(name = "support_ticket")
public class SupportTicket {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne
	private Conversation conversation;
	@ManyToOne(optional = false)
	private Customer customer;
	@Column(nullable = false)
	private String subject;
	@Column(columnDefinition = "text")
	private String description;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private SupportTicketStatus status = SupportTicketStatus.OPEN;
	private String priority = "NORMAL";
	@ManyToOne
	private ActorIdentity assignedAgent;
	private Instant assignedAt;
	@ManyToOne
	private ActorIdentity escalatedBy;
	@Column(columnDefinition = "text")
	private String escalationReason;
	private Instant escalatedAt;
	private Instant createdAt = Instant.now();
	private Instant updatedAt = Instant.now();

	protected SupportTicket() {}
	public SupportTicket(Customer customer, Conversation conversation, String subject, String description) {
		this.customer = customer;
		this.conversation = conversation;
		this.subject = subject;
		this.description = description;
	}
	public Long getId() { return id; }
	public Customer getCustomer() { return customer; }
	public String getSubject() { return subject; }
	public String getDescription() { return description; }
	public SupportTicketStatus getStatus() { return status; }
	public String getPriority() { return priority; }
	public Conversation getConversation() { return conversation; }
	public Instant getCreatedAt() { return createdAt; }
	public ActorIdentity getAssignedAgent() { return assignedAgent; }
	public Instant getAssignedAt() { return assignedAt; }
	public ActorIdentity getEscalatedBy() { return escalatedBy; }
	public String getEscalationReason() { return escalationReason; }
	public Instant getEscalatedAt() { return escalatedAt; }
	public Instant getUpdatedAt() { return updatedAt; }

	public void assign(ActorIdentity agent) {
		if (status == SupportTicketStatus.RESOLVED) throw new ConflictException("Resolved tickets cannot be assigned");
		this.assignedAgent = agent;
		this.assignedAt = Instant.now();
		this.status = SupportTicketStatus.IN_PROGRESS;
		this.updatedAt = assignedAt;
	}

	public void escalate(String reason, ActorIdentity actor) {
		if (status == SupportTicketStatus.RESOLVED) throw new ConflictException("Resolved tickets cannot be escalated");
		if (status == SupportTicketStatus.ESCALATED) throw new ConflictException("Ticket is already escalated");
		this.status = SupportTicketStatus.ESCALATED;
		this.escalationReason = reason;
		this.escalatedBy = actor;
		this.escalatedAt = Instant.now();
		this.updatedAt = escalatedAt;
	}

	public void transition(SupportTicketStatus target) {
		boolean allowed = switch (status) {
			case OPEN -> target == SupportTicketStatus.IN_PROGRESS
					|| target == SupportTicketStatus.ESCALATED
					|| target == SupportTicketStatus.RESOLVED;
			case IN_PROGRESS -> target == SupportTicketStatus.ESCALATED
					|| target == SupportTicketStatus.RESOLVED;
			case ESCALATED -> target == SupportTicketStatus.IN_PROGRESS
					|| target == SupportTicketStatus.RESOLVED;
			case RESOLVED -> false;
		};
		if (!allowed) throw new ConflictException("Invalid support ticket status transition");
		this.status = target;
		this.updatedAt = Instant.now();
	}
}
