package com.tomato.ai.entity;

import java.time.Instant;

import com.tomato.support.entity.Conversation;
import jakarta.persistence.*;

@Entity
@Table(name = "ai_interaction_log")
public class AiInteractionLog {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(optional = false)
	private Conversation conversation;
	@Column(nullable = false, length = 32)
	private String provider;
	private String model;
	@Column(name = "latency_ms")
	private Long latencyMs;
	@Column(nullable = false, length = 16)
	private String outcome;
	@Column(name = "error_message")
	private String errorMessage;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected AiInteractionLog() {}

	public AiInteractionLog(Conversation conversation, String provider, String model,
			long latencyMs, String outcome, String errorMessage) {
		this.conversation = conversation;
		this.provider = provider;
		this.model = model;
		this.latencyMs = latencyMs;
		this.outcome = outcome;
		this.errorMessage = errorMessage;
	}
}
