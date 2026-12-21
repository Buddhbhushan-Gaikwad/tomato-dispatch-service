package com.tomato.dispatch.repository;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.dispatch.entity.RiderOffer;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, Long> {
	List<RiderOffer> findByRiderIdAndAcceptedAtIsNullAndExpiredAtIsNullAndRejectedAtIsNullOrderByCreatedAtDesc(Long riderId);
	Optional<RiderOffer> findByIdAndRiderId(Long id, Long riderId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from RiderOffer o where o.id = :id and o.rider.id = :riderId")
	Optional<RiderOffer> lockByIdAndRiderId(@Param("id") Long id, @Param("riderId") Long riderId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from RiderOffer o where o.order.id = :orderId "
			+ "and o.acceptedAt is null and o.expiredAt is null and o.rejectedAt is null")
	Optional<RiderOffer> lockPendingByOrderId(@Param("orderId") Long orderId);

	boolean existsByOrderIdAndRiderId(Long orderId, Long riderId);
	Optional<RiderOffer> findFirstByOrderIdAndRiderIdOrderByCreatedAtDesc(Long orderId, Long riderId);
	long deleteByOrderId(Long orderId);
}
