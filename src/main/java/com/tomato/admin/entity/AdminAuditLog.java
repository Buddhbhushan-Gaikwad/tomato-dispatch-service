package com.tomato.admin.entity;

import java.time.Instant;

import com.tomato.user.entity.ActorIdentity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "admin_audit_log")
public class AdminAuditLog {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "actor_id", nullable = false)
	private ActorIdentity actor;
	@Column(name = "action_type", nullable = false, length = 100)
	private String actionType;
	@Column(name = "target_type", nullable = false, length = 100)
	private String targetType;
	@Column(name = "target_id", nullable = false, length = 100)
	private String targetId;
	@Column(nullable = false, columnDefinition = "text")
	private String metadata;
	@Column(nullable = false)
	private Instant occurredAt = Instant.now();

	protected AdminAuditLog() {}

	public AdminAuditLog(ActorIdentity actor, String actionType, String targetType,
			String targetId, String metadata) {
		this.actor = actor;
		this.actionType = actionType;
		this.targetType = targetType;
		this.targetId = targetId;
		this.metadata = metadata;
	}

	public Long getId() { return id; }
	public ActorIdentity getActor() { return actor; }
	public String getActionType() { return actionType; }
	public String getTargetType() { return targetType; }
	public String getTargetId() { return targetId; }
	public String getMetadata() { return metadata; }
	public Instant getOccurredAt() { return occurredAt; }
}
