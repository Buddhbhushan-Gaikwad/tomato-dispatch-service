package com.tomato.support.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.tomato.user.entity.Customer;
import jakarta.persistence.*;

@Entity
@Table(name = "conversation")
public class Conversation {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(optional = false)
	private Customer customer;
	private String title;
	private String status = "OPEN";
	private Instant createdAt = Instant.now();
	private Instant updatedAt = Instant.now();
	@OneToMany(mappedBy = "conversation", cascade = CascadeType.ALL)
	private List<ConversationMessage> messages = new ArrayList<>();

	protected Conversation() {}
	public Conversation(Customer customer, String title) { this.customer = customer; this.title = title; }
	public Long getId() { return id; }
	public Customer getCustomer() { return customer; }
	public String getTitle() { return title; }
	public String getStatus() { return status; }
	public Instant getCreatedAt() { return createdAt; }
	public List<ConversationMessage> getMessages() { return messages; }
	public void addMessage(ConversationMessage message) {
		messages.add(message);
		message.setConversation(this);
		this.updatedAt = Instant.now();
	}
	public void setStatus(String status) { this.status = status; }
}
