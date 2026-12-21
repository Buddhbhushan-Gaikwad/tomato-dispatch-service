package com.tomato.dispatch.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.dispatch.entity.DispatchException;

public interface DispatchExceptionRepository extends JpaRepository<DispatchException, Long> {
	Optional<DispatchException> findByOrderId(Long orderId);
	long deleteByOrderId(Long orderId);
}
