package com.tomato.restaurant.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tomato.restaurant.entity.DeactivationRequestStatus;
import com.tomato.restaurant.entity.RestaurantDeactivationRequest;

public interface RestaurantDeactivationRequestRepository
		extends JpaRepository<RestaurantDeactivationRequest, Long> {
	Optional<RestaurantDeactivationRequest> findFirstByRestaurantIdOrderByRequestedAtDesc(Long restaurantId);
	Optional<RestaurantDeactivationRequest> findFirstByRestaurantIdAndStatusOrderByRequestedAtDesc(
			Long restaurantId, DeactivationRequestStatus status);
	List<RestaurantDeactivationRequest> findByStatusOrderByRequestedAtAsc(DeactivationRequestStatus status);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from RestaurantDeactivationRequest r where r.id = :id")
	Optional<RestaurantDeactivationRequest> lockById(@Param("id") Long id);
}