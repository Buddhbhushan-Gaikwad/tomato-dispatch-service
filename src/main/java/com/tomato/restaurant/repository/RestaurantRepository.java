package com.tomato.restaurant.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tomato.restaurant.entity.Restaurant;

public interface RestaurantRepository extends JpaRepository<Restaurant, Long> {
	List<Restaurant> findByActiveTrue();
	Optional<Restaurant> findByActor_Subject(String subject);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Restaurant r where r.id = :id")
	Optional<Restaurant> lockById(@Param("id") Long id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Restaurant r where r.actor.subject = :subject")
	Optional<Restaurant> lockByActorSubject(@Param("subject") String subject);
}
