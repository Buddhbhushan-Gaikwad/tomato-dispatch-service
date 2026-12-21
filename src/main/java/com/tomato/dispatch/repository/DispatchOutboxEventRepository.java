package com.tomato.dispatch.repository;

import java.util.Optional;
import java.util.List;
import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import com.tomato.dispatch.entity.DispatchOutboxEvent;

public interface DispatchOutboxEventRepository extends JpaRepository<DispatchOutboxEvent, Long> {
	Optional<DispatchOutboxEvent> findByOrderIdAndEventType(Long orderId, String eventType);
	long deleteByOrderIdAndEventType(Long orderId, String eventType);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select e from DispatchOutboxEvent e where e.processedAt is null "
			+ "and e.deadLetteredAt is null and e.availableAt <= :now order by e.availableAt, e.id")
	List<DispatchOutboxEvent> findDue(@Param("now") Instant now, Pageable pageable);
}
