package com.tomato.user.entity;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
@Table(name = "customer")
public class Customer {
	@Id
	private Long id;
	@OneToOne
	@MapsId
	@JoinColumn(name = "id")
	private ActorIdentity actor;
	@Column(nullable = false)
	private Instant createdAt = Instant.now();

	protected Customer() {}
	public Customer(ActorIdentity actor) { this.actor = actor; }
	public Long getId() { return id; }
	public ActorIdentity getActor() { return actor; }
}
