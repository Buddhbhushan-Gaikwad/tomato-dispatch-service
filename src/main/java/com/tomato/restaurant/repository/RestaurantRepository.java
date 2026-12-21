package com.tomato.restaurant.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.restaurant.entity.Restaurant;

public interface RestaurantRepository extends JpaRepository<Restaurant, Long> {
	List<Restaurant> findByActiveTrue();
	java.util.Optional<Restaurant> findByActor_Subject(String subject);
}
