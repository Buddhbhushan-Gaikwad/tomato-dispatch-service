package com.tomato.user.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "account_credential")
public class AccountCredential {
	@Id
	private Long id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@MapsId
	@JoinColumn(name = "id")
	private ActorIdentity actor;

	@Column(nullable = false, unique = true, length = 254)
	private String username;

	@Column(name = "password_hash", nullable = false)
	private String passwordHash;

	@Column(nullable = false, length = 32)
	private String role;

	@Column(nullable = false, columnDefinition = "boolean default true")
	private boolean enabled = true;

	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected AccountCredential() {}

	public AccountCredential(ActorIdentity actor, String username, String passwordHash, String role) {
		this.actor = actor;
		this.username = username;
		this.passwordHash = passwordHash;
		this.role = role;
	}

	public Long getId() { return id; }
	public ActorIdentity getActor() { return actor; }
	public String getUsername() { return username; }
	public String getPasswordHash() { return passwordHash; }
	public String getRole() { return role; }
	public boolean isEnabled() { return enabled; }
	public void setRole(String role) { this.role = role; }
	public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
