package com.tomato.support.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.support.entity.SupportTicketMessage;

public interface SupportTicketMessageRepository extends JpaRepository<SupportTicketMessage, Long> {
	List<SupportTicketMessage> findByTicketIdOrderByCreatedAtAsc(Long ticketId);
	long deleteByTicketId(Long ticketId);
}
