package com.tomato.ai.facade;

import org.springframework.stereotype.Component;

import com.tomato.order.entity.OrderStatus;

@Component
public class DelayReasonClassifier {
	public DelayClassification classify(OrderStatus status, String paymentStatus,
			boolean riderAssigned, boolean riderLocationAvailable, String dispatchIssue) {
		if (dispatchIssue != null && !dispatchIssue.isBlank()) {
			return new DelayClassification("DISPATCH_EXCEPTION", dispatchIssue);
		}
		return switch (status) {
			case PLACED -> "SUCCEEDED".equals(paymentStatus)
					? new DelayClassification("AWAITING_RESTAURANT_ACCEPTANCE",
							"Payment succeeded; the restaurant has not accepted the order yet.")
					: new DelayClassification("PAYMENT_NOT_CONFIRMED",
							"Payment has not been confirmed, so restaurant acceptance is blocked.");
			case ACCEPTED -> new DelayClassification("RESTAURANT_PREPARING",
					"The restaurant accepted the order; it is not marked ready yet.");
			case READY -> !riderAssigned
					? new DelayClassification("AWAITING_RIDER",
							"The order is ready but no rider has accepted an offer.")
					: !riderLocationAvailable
							? new DelayClassification("RIDER_LOCATION_STALE",
									"The assigned rider has not sent a fresh location.")
							: new DelayClassification("RIDER_TRAVELLING_TO_PICKUP",
									"The order is ready and the assigned rider is travelling to pickup.");
			case PICKED_UP -> !riderAssigned
					? new DelayClassification("RIDER_ASSIGNMENT_MISSING",
							"The order is marked picked up but no rider assignment is recorded.")
					: !riderLocationAvailable
					? new DelayClassification("RIDER_LOCATION_STALE_AFTER_PICKUP",
							"The order was picked up but the rider location is not fresh.")
					: new DelayClassification("IN_TRANSIT",
							"The rider has picked up the order and is travelling to delivery.");
			case DELIVERED -> new DelayClassification("DELIVERED", "The order is delivered.");
			case CANCELLED -> new DelayClassification("CANCELLED", "The order was cancelled.");
		};
	}

	public record DelayClassification(String reasonCode, String summary) {}
}
