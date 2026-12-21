package com.tomato.user.entity;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
@Table(name = "actor_identity")
public class ActorIdentity {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Column(nullable = false, unique = true)
	private String subject;
	@Column(name = "display_name", length = 200)
	private String displayName;
	@Column(length = 40)
	private String phone;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected ActorIdentity() {}
	public ActorIdentity(String subject) { this(subject, null, null); }
	public ActorIdentity(String subject, String displayName, String phone) {
		this.subject = subject;
		this.displayName = displayName;
		this.phone = phone;
	}
	public Long getId() { return id; }
	public String getSubject() { return subject; }
	public String getDisplayName() { return displayName; }
	public String getPhone() { return phone; }
}
