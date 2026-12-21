package com.tomato.admin;

import java.time.Instant;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.admin.repository.AdminAuditLogRepository;

@RestController
@RequestMapping("/api/admin/audit-logs")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAuditController {
	private final AdminAuditLogRepository logs;

	public AdminAuditController(AdminAuditLogRepository logs) {
		this.logs = logs;
	}

	@GetMapping
	public AuditPage list(@RequestParam(required = false) String actionType,
			@RequestParam(required = false) String targetType,
			@RequestParam(required = false) String targetId,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		if (page < 0 || size < 1 || size > 100) {
			throw new IllegalArgumentException("page must be non-negative and size must be from 1 to 100");
		}
		var result = logs.findFiltered(blankToNull(actionType), blankToNull(targetType),
				blankToNull(targetId), PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt")));
		return new AuditPage(result.getContent().stream().map(a -> new AuditEntry(a.getId(),
				a.getActor().getId(), a.getActionType(), a.getTargetType(), a.getTargetId(),
				a.getOccurredAt(), a.getMetadata())).toList(), result.getNumber(), result.getSize(),
				result.getTotalElements(), result.getTotalPages());
	}

	private String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	public record AuditEntry(Long id, Long actorId, String actionType, String targetType,
			String targetId, Instant occurredAt, String metadata) {}
	public record AuditPage(java.util.List<AuditEntry> items, int page, int size,
			long totalElements, int totalPages) {}
}
