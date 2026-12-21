package com.tomato.order.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.order.entity.IdempotencyRecord;
import com.tomato.order.entity.IdempotencyRecordId;

public interface IdempotencyRecordRepository
		extends JpaRepository<IdempotencyRecord, IdempotencyRecordId> {
	Optional<IdempotencyRecord> findByCustomerIdAndIdempotencyKey(Long customerId, String key);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from IdempotencyRecord r where r.customer.id = :customerId and r.idempotencyKey = :key")
	Optional<IdempotencyRecord> lockByCustomerAndKey(@Param("customerId") Long customerId,
			@Param("key") String key);
	long deleteByOrderId(Long orderId);
}
