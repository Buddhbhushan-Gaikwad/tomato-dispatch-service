package com.tomato.tracking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.tomato.order.entity.OrderStatus;

class EtaEstimatorTests {
	private final EtaEstimator estimator = new EtaEstimator(25, 1.3, 3);

	@Test
	void estimatesReadyOrderViaPickupAndDeliveryAndPickedUpOrderToDelivery() {
		var ready = estimator.estimate(OrderStatus.READY, 18.405, 76.56,
				new BigDecimal("18.400000"), new BigDecimal("76.560000"),
				new BigDecimal("18.412000"), new BigDecimal("76.560000"));
		var pickedUp = estimator.estimate(OrderStatus.PICKED_UP, 18.405, 76.56,
				new BigDecimal("18.400000"), new BigDecimal("76.560000"),
				new BigDecimal("18.412000"), new BigDecimal("76.560000"));

		assertTrue(ready.etaMinutes() > pickedUp.etaMinutes());
		assertEquals(0.56, ready.distanceToNextStopKm(), 0.01);
		assertEquals(0.78, pickedUp.distanceToNextStopKm(), 0.01);
	}

	@Test
	void doesNotEstimateWithoutAnActiveDeliveryLeg() {
		assertNull(estimator.estimate(OrderStatus.ACCEPTED, 18.405, 76.56,
				new BigDecimal("18.400000"), new BigDecimal("76.560000"),
				new BigDecimal("18.412000"), new BigDecimal("76.560000")));
	}
}
