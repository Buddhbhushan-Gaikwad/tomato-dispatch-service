package com.tomato.support.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.*;

@Entity
@Table(name = "support_ticket_message")
public class SupportTicketMessage {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(optional = false)
	@JoinColumn(name = "ticket_id")
	private SupportTicket ticket;
	@ManyToOne
	@JoinColumn(name = "sender_actor_id")
	private ActorIdentity sender;
	@Column(nullable = false)
	private String content;
	@Column(name = "internal_note", nullable = false)
	private boolean internalNote;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected SupportTicketMessage() {}

	public SupportTicketMessage(SupportTicket ticket, ActorIdentity sender,
			String content, boolean internalNote) {
		this.ticket = ticket;
		this.sender = sender;
		this.content = content;
		this.internalNote = internalNote;
	}

	public Long getId() { return id; }
	public String getSenderSubject() { return sender == null ? "SYSTEM" : sender.getSubject(); }
	public String getContent() { return content; }
	public boolean isInternalNote() { return internalNote; }
	public Instant getCreatedAt() { return createdAt; }
}
