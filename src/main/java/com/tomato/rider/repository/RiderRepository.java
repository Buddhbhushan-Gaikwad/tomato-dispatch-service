package com.tomato.rider.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import com.tomato.rider.entity.Rider;

public interface RiderRepository extends JpaRepository<Rider, Long> {
	List<Rider> findByActiveTrueAndAvailableTrue();
	Optional<Rider> findByActor_Subject(String subject);
	boolean existsByActor_Subject(String subject);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Rider r where r.id = :id")
	Optional<Rider> lockById(@Param("id") Long id);
}
