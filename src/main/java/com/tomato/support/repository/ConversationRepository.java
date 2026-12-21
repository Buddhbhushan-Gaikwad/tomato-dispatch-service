package com.tomato.support.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.support.entity.Conversation;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
	List<Conversation> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
	java.util.Optional<Conversation> findByIdAndCustomerId(Long id, Long customerId);
}
