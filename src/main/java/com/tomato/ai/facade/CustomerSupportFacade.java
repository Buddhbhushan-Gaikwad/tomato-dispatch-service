package com.tomato.ai.facade;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.ai.facade.DelayReasonClassifier.DelayClassification;
import com.tomato.dispatch.repository.DispatchExceptionRepository;
import com.tomato.dispatch.repository.RiderAssignmentRepository;
import com.tomato.order.dto.OrderDetailResponse;
import com.tomato.order.OrderService;
import com.tomato.order.entity.OrderRecord;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.entity.Payment;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.support.entity.Conversation;
import com.tomato.support.entity.ConversationMessage;
import com.tomato.support.repository.ConversationRepository;
import com.tomato.tracking.EtaEstimator;
import com.tomato.user.repository.CustomerRepository;

@Component
public class CustomerSupportFacade {
	private final CustomerRepository customers;
	private final ConversationRepository conversations;
	private final OrderService orders;
	private final OrderRepository orderRecords;
	private final PaymentRepository payments;
	private final RiderAssignmentRepository assignments;
	private final RiderLocationService locations;
	private final DispatchExceptionRepository dispatchExceptions;
	private final EtaEstimator etaEstimator;
	private final DelayReasonClassifier delayClassifier;

	public CustomerSupportFacade(CustomerRepository customers,
			ConversationRepository conversations, OrderService orders,
			OrderRepository orderRecords, PaymentRepository payments,
			RiderAssignmentRepository assignments, RiderLocationService locations,
			DispatchExceptionRepository dispatchExceptions, EtaEstimator etaEstimator,
			DelayReasonClassifier delayClassifier) {
		this.customers = customers;
		this.conversations = conversations;
		this.orders = orders;
		this.orderRecords = orderRecords;
		this.payments = payments;
		this.assignments = assignments;
		this.locations = locations;
		this.dispatchExceptions = dispatchExceptions;
		this.etaEstimator = etaEstimator;
		this.delayClassifier = delayClassifier;
	}

	@Transactional
	public Conversation createConversation(Authentication auth, String message) {
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		var customer = customers.findByActor_Subject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
		Conversation conversation = new Conversation(customer, "AI support");
		conversation.addMessage(new ConversationMessage("CUSTOMER", message));
		return conversations.save(conversation);
	}

	@Transactional
	public void addAssistantMessage(Long conversationId, String content) {
		Conversation conversation = conversations.findById(conversationId)
				.orElseThrow(() -> new ApiNotFoundException("Conversation not found"));
		conversation.addMessage(new ConversationMessage("ASSISTANT", content));
	}

	@Transactional(readOnly = true)
	public CustomerOrderContext getOrderContext(Authentication auth, Long orderId) {
		OrderDetailResponse order = orders.get(auth, orderId);
		String subject = auth.getPrincipal() instanceof Jwt jwt ? jwt.getSubject() : auth.getName();
		var customer = customers.findByActor_Subject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Customer not found"));
		OrderRecord orderRecord = orderRecords.findByIdAndCustomerId(orderId, customer.getId())
				.orElseThrow(() -> new ApiNotFoundException("Order not found"));
		if (!orderRecord.getCustomer().getActor().getSubject().equals(subject)) {
			throw new AccessDeniedException("Forbidden");
		}
		PaymentContext payment = payments.findFirstByOrderIdOrderByCreatedAtDesc(orderId)
				.map(this::paymentContext)
				.orElseGet(() -> new PaymentContext("UNPAID", order.total(),
						orderRecord.getCurrencyCode(), null));

		RiderContext rider = assignments.findByOrderId(orderId)
				.map(assignment -> riderContext(assignment.getRider().getId(),
						assignment.getRider().getActor().getDisplayName()))
				.orElse(null);
		Double distanceToPickup = rider == null || !rider.locationAvailable()
				|| order.restaurant().latitude() == null || order.restaurant().longitude() == null
				? null : distanceKm(rider.latitude(), rider.longitude(),
						order.restaurant().latitude(), order.restaurant().longitude());
		Double distanceToDelivery = rider == null || !rider.locationAvailable()
				|| order.deliveryLocation() == null || order.deliveryLocation().lat() == null
				|| order.deliveryLocation().lng() == null
				? null : distanceKm(rider.latitude(), rider.longitude(),
						order.deliveryLocation().lat(), order.deliveryLocation().lng());
		OrderStatus orderStatus = OrderStatus.valueOf(order.status());
		EtaEstimator.Estimate estimate = rider == null || !rider.locationAvailable()
				? null : etaEstimator.estimate(orderStatus,
						rider.latitude(), rider.longitude(), order.restaurant().latitude(),
						order.restaurant().longitude(), order.deliveryLocation().lat(),
						order.deliveryLocation().lng());
		String dispatchIssue = dispatchExceptions.findByOrderId(orderId)
				.map(e -> e.getReason()).orElse(null);
		DelayClassification delayClassification = delayClassifier.classify(orderStatus,
				payment.status(), rider != null,
				rider != null && rider.locationAvailable(), dispatchIssue);
		String etaStatus = estimate != null ? "ESTIMATED"
				: rider == null ? "UNAVAILABLE_NO_ASSIGNED_RIDER"
				: !rider.locationAvailable() ? "UNAVAILABLE_NO_FRESH_RIDER_LOCATION"
				: "UNAVAILABLE_ORDER_NOT_READY_FOR_DELIVERY";

		return new CustomerOrderContext(order.id(), order.status(), order.total(),
				order.items(),
				new PickupLocation(order.restaurant().name(), order.restaurant().address(),
						order.restaurant().latitude(), order.restaurant().longitude()),
				new DeliveryLocation(order.deliveryAddress(), order.deliveryLocation().lat(),
						order.deliveryLocation().lng()),
				payment, rider, distanceToPickup, distanceToDelivery,
				"STRAIGHT_LINE_APPROXIMATION",
				estimate == null ? null : estimate.estimatedRoadDistanceKm(),
				estimate == null ? null : estimate.etaMinutes(), etaStatus,
				delayClassification, dispatchIssue);
	}

	private PaymentContext paymentContext(Payment payment) {
		return new PaymentContext(payment.getStatus(), payment.getAmount(),
				payment.getCurrencyCode(), payment.getUpdatedAt());
	}

	private RiderContext riderContext(Long riderId, String name) {
		RiderLocationService.Location point = locations.current(riderId);
		if (point == null) return new RiderContext(riderId, name, false, null, null, null);
		return new RiderContext(riderId, name, true, point.latitude(),
				point.longitude(), point.lastSeen());
	}

	private double distanceKm(double latitude1, double longitude1,
			BigDecimal latitude2, BigDecimal longitude2) {
		double lat1 = Math.toRadians(latitude1);
		double lat2 = Math.toRadians(latitude2.doubleValue());
		double deltaLat = lat2 - lat1;
		double deltaLng = Math.toRadians(longitude2.doubleValue() - longitude1);
		double haversine = Math.pow(Math.sin(deltaLat / 2), 2)
				+ Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(deltaLng / 2), 2);
		haversine = Math.max(0, Math.min(1, haversine));
		double distance = 6371.0088 * 2 * Math.atan2(
				Math.sqrt(haversine), Math.sqrt(1 - haversine));
		return Math.round(distance * 100.0) / 100.0;
	}

	public record CustomerOrderContext(Long orderId, String status, BigDecimal total,
			List<OrderDetailResponse.ItemSummary> items,
			PickupLocation pickupLocation, DeliveryLocation deliveryLocation,
			PaymentContext payment, RiderContext rider,
			Double straightLineKmToPickup, Double straightLineKmToDelivery,
			String distanceBasis, Double estimatedRoadDistanceKm,
			Integer etaMinutes, String etaStatus, DelayClassification delayClassification,
			String dispatchIssue) {}
	public record PickupLocation(String restaurantName, String address,
			BigDecimal latitude, BigDecimal longitude) {}
	public record DeliveryLocation(String address, BigDecimal latitude, BigDecimal longitude) {}
	public record PaymentContext(String status, BigDecimal amount,
			String currencyCode, Instant updatedAt) {}
	public record RiderContext(Long riderId, String name, boolean locationAvailable,
			Double latitude, Double longitude, Instant lastSeen) {}
}
