package com.tomato.support.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.*;

@Entity
@Table(name = "conversation_message")
public class ConversationMessage {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(optional = false)
	private Conversation conversation;
	@Column(nullable = false)
	private String senderType;
	@ManyToOne
	private ActorIdentity senderActor;
	@Column(nullable = false)
	private String content;
	private Instant createdAt = Instant.now();

	protected ConversationMessage() {}
	public ConversationMessage(String senderType, String content) {
		this.senderType = senderType;
		this.content = content;
	}
	public Long getId() { return id; }
	public String getSenderType() { return senderType; }
	public String getContent() { return content; }
	public Instant getCreatedAt() { return createdAt; }
	void setConversation(Conversation conversation) { this.conversation = conversation; }
}
