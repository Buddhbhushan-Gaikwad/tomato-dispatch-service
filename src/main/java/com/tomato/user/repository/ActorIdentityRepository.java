package com.tomato.user.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.user.entity.ActorIdentity;

public interface ActorIdentityRepository extends JpaRepository<ActorIdentity, Long> {
	Optional<ActorIdentity> findBySubject(String subject);
}
