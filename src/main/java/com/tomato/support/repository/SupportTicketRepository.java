package com.tomato.support.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.support.entity.SupportTicket;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, Long> {
	List<SupportTicket> findAllByOrderByCreatedAtDesc();
	List<SupportTicket> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
	List<SupportTicket> findByAssignedAgentIdOrderByCreatedAtDesc(Long assignedAgentId);
	java.util.Optional<SupportTicket> findByIdAndCustomerId(Long id, Long customerId);
	java.util.Optional<SupportTicket> findByIdAndAssignedAgentId(Long id, Long assignedAgentId);
}
