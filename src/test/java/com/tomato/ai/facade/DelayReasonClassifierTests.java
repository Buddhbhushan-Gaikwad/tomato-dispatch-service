package com.tomato.ai.facade;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.tomato.order.entity.OrderStatus;

class DelayReasonClassifierTests {
	private final DelayReasonClassifier classifier = new DelayReasonClassifier();

	@Test
	void classifiesOperationalBlockersFromOrderAndDispatchState() {
		assertEquals("PAYMENT_NOT_CONFIRMED", classifier.classify(
				OrderStatus.PLACED, "UNPAID", false, false, null).reasonCode());
		assertEquals("AWAITING_RIDER", classifier.classify(
				OrderStatus.READY, "SUCCEEDED", false, false, null).reasonCode());
		assertEquals("RIDER_LOCATION_STALE", classifier.classify(
				OrderStatus.READY, "SUCCEEDED", true, false, null).reasonCode());
		assertEquals("DISPATCH_EXCEPTION", classifier.classify(
				OrderStatus.PICKED_UP, "SUCCEEDED", true, true, "Rider offline").reasonCode());
	}
}
