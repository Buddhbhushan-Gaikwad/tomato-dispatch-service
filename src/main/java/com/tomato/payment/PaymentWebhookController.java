package com.tomato.payment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.entity.Payment;
import com.tomato.payment.entity.PaymentWebhookEvent;
import com.tomato.payment.repository.PaymentRepository;
import com.tomato.payment.repository.PaymentWebhookEventRepository;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {
	private final ObjectMapper mapper;
	private final OrderRepository orders;
	private final PaymentWebhookEventRepository events;
	private final PaymentRepository payments;
	private final String secret;
	private final long toleranceSeconds;

	public PaymentWebhookController(ObjectMapper mapper, OrderRepository orders,
			PaymentWebhookEventRepository events, PaymentRepository payments,
			@Value("${tomato.payment.webhook-secret}") String secret,
			@Value("${tomato.payment.timestamp-tolerance-seconds:300}") long toleranceSeconds) {
		this.mapper = mapper;
		this.orders = orders;
		this.events = events;
		this.payments = payments;
		this.secret = secret;
		this.toleranceSeconds = toleranceSeconds;
	}

	@PostMapping("/webhook")
	@Transactional
	public ResponseEntity<?> webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
			@RequestBody byte[] rawBody) {
		if (secret == null || secret.isBlank()) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
		SignatureParts parts = parseSignature(signature);
		if (parts == null) return ResponseEntity.badRequest().body("Malformed X-Signature header");
		long timestamp;
		try {
			timestamp = Long.parseLong(parts.timestamp());
		} catch (NumberFormatException e) {
			return ResponseEntity.badRequest().body("Malformed signature timestamp");
		}
		long nowSeconds = Instant.now().getEpochSecond();
		if (timestamp < nowSeconds - toleranceSeconds || timestamp > nowSeconds + toleranceSeconds) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Webhook timestamp expired");
		}

		byte[] supplied;
		try {
			supplied = hex(parts.signature());
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body("Malformed signature digest");
		}
		if (supplied.length != 32 || !MessageDigest.isEqual(sign(parts.timestamp(), rawBody), supplied)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid webhook signature");
		}

		JsonNode body;
		try {
			body = mapper.readTree(rawBody);
		} catch (Exception e) {
			return ResponseEntity.badRequest().body("Malformed JSON body");
		}
		JsonNode data = body.path("data");
		String eventId = body.path("id").asText("");
		String type = body.path("type").asText("");
		if (eventId.isBlank() || eventId.length() > 200 || !"payment.succeeded".equals(type)
				|| !data.path("order_id").isIntegralNumber() || !data.path("amount").isNumber()) {
			return ResponseEntity.badRequest().body("Invalid payment event");
		}
		long orderId = data.path("order_id").asLong();
		BigDecimal amount = data.path("amount").decimalValue();
		if (orderId <= 0 || amount.signum() < 0 || amount.scale() > 2) {
			return ResponseEntity.badRequest().body("Invalid payment event values");
		}
		byte[] canonicalHash = canonicalHash(eventId, type, orderId, amount);
		var existing = events.findById(eventId);
		if (existing.isPresent()) {
			if (!MessageDigest.isEqual(existing.get().getCanonicalHash(), canonicalHash)) {
				return ResponseEntity.status(HttpStatus.CONFLICT).body("Event ID was already used with different data");
			}
			return ResponseEntity.ok(new WebhookResponse(eventId, "duplicate"));
		}

		var order = orders.findById(orderId).orElse(null);
		if (order == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Order not found");
		if (amount.compareTo(order.getTotal()) != 0) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body("Payment amount does not match order total");
		}
		PaymentWebhookEvent event = events.save(new PaymentWebhookEvent(
				eventId, type, order, amount.setScale(2), canonicalHash));
		payments.save(new Payment(order, event, amount.setScale(2), "SUCCEEDED"));
		return ResponseEntity.ok(new WebhookResponse(eventId, "processed"));
	}

	private SignatureParts parseSignature(String header) {
		if (header == null) return null;
		String timestamp = null;
		String digest = null;
		for (String part : header.split(",")) {
			String[] pair = part.trim().split("=", 2);
			if (pair.length != 2) continue;
			if (pair[0].equals("t")) timestamp = pair[1];
			if (pair[0].equals("v1")) digest = pair[1];
		}
		return timestamp == null || digest == null ? null : new SignatureParts(timestamp, digest);
	}

	private byte[] sign(String timestamp, byte[] rawBody) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
			return mac.doFinal(rawBody);
		} catch (Exception e) {
			throw new IllegalStateException("Could not verify payment webhook signature");
		}
	}

	private byte[] canonicalHash(String eventId, String type, long orderId, BigDecimal amount) {
		try {
			String canonical = eventId + "\n" + type + "\n" + orderId + "\n" + amount.stripTrailingZeros().toPlainString();
			return MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
		} catch (Exception e) {
			throw new IllegalStateException("Could not fingerprint payment event");
		}
	}

	private byte[] hex(String value) {
		if (value.length() != 64) throw new IllegalArgumentException();
		byte[] bytes = new byte[32];
		for (int i = 0; i < bytes.length; i++) {
			int index = i * 2;
			try {
				bytes[i] = (byte) Integer.parseInt(value.substring(index, index + 2), 16);
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("Invalid hexadecimal signature", e);
			}
		}
		return bytes;
	}

	private record SignatureParts(String timestamp, String signature) {}
	public record WebhookResponse(String eventId, String outcome) {}
}
