package com.tomato.dispatch.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.dispatch.entity.RiderAssignmentHistory;

public interface RiderAssignmentHistoryRepository extends JpaRepository<RiderAssignmentHistory, Long> {
	long deleteByOrderId(Long orderId);
	long countByOrderId(Long orderId);
}
