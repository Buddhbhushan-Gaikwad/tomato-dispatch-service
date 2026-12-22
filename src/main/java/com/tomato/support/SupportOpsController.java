package com.tomato.support;

import java.time.Instant;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.ai.facade.DelayReasonClassifier;
import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.rider.RiderLocationService;

@RestController
@RequestMapping("/api/support/ops")
@PreAuthorize("hasAnyRole('SUPPORT_AGENT','ADMIN')")
public class SupportOpsController {
	private final OrderRepository orders;
	private final PaymentRepository payments;
	private final RiderAssignmentRepository assignments;
	private final RiderLocationService locations;
	private final DispatchExceptionRepository dispatchExceptions;
	private final DelayReasonClassifier classifier;

	public SupportOpsController(OrderRepository orders, PaymentRepository payments,
			RiderAssignmentRepository assignments, RiderLocationService locations,
			DispatchExceptionRepository dispatchExceptions, DelayReasonClassifier classifier) {
		this.orders = orders;
		this.payments = payments;
		this.assignments = assignments;
		this.locations = locations;
		this.dispatchExceptions = dispatchExceptions;
		this.classifier = classifier;
	}

	@GetMapping("/orders/{orderId}/delay")
	@Transactional(readOnly = true)
	public DelayResponse classifyDelay(@PathVariable Long orderId) {
		var order = orders.findById(orderId)
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		var assignment = assignments.findByOrderId(orderId);
		Long riderId = assignment.map(a -> a.getRider().getId()).orElse(null);
		var location = riderId == null ? null : locations.current(riderId);
		String paymentStatus = payments.findFirstByOrderIdOrderByCreatedAtDesc(orderId)
				.map(payment -> payment.getStatus()).orElse("UNPAID");
		String dispatchIssue = dispatchExceptions.findByOrderId(orderId)
				.map(issue -> issue.getReason()).orElse(null);
		var classification = classifier.classify(order.getStatus(), paymentStatus,
				riderId != null, location != null, dispatchIssue);
		return new DelayResponse(orderId, order.getStatus().name(),
				classification.reasonCode(), classification.summary(), riderId,
				location != null, location == null ? null : location.lastSeen(), dispatchIssue);
	}

	public record DelayResponse(Long orderId, String status, String reasonCode,
			String summary, Long riderId, boolean riderLocationAvailable,
			Instant riderLastSeen, String dispatchIssue) {}
}
