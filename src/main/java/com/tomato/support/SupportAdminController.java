package com.tomato.support;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.admin.AdminAuditService;
import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.common.exception.ConflictException;
import com.tomato.support.entity.SupportTicket;
import com.tomato.support.repository.SupportTicketRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.repository.AccountCredentialRepository;

@RestController
@RequestMapping("/api/admin/support")
@PreAuthorize("hasRole('ADMIN')")
public class SupportAdminController {
	private final SupportTicketRepository tickets;
	private final AccountCredentialRepository credentials;
	private final AdminAuditService audit;

	public SupportAdminController(SupportTicketRepository tickets,
			AccountCredentialRepository credentials, AdminAuditService audit) {
		this.tickets = tickets;
		this.credentials = credentials;
		this.audit = audit;
	}

	@GetMapping("/agents")
	@Transactional(readOnly = true)
	public List<SupportAgent> agents() {
		return credentials.findByRoleAndEnabledTrueOrderByUsername("SUPPORT_AGENT").stream()
				.map(account -> new SupportAgent(account.getId(), account.getActor().getDisplayName(),
						account.getUsername()))
				.toList();
	}

	@PatchMapping("/tickets/{ticketId}/assign")
	@Transactional
	public AssignmentResponse assign(Authentication auth, @PathVariable Long ticketId,
			@Valid @RequestBody AssignmentRequest request) {
		SupportTicket ticket = tickets.findById(ticketId)
				.orElseThrow(() -> new ApiNotFoundException("Ticket not found"));
		AccountCredential agent = credentials.findById(request.supportAgentId())
				.orElseThrow(() -> new ApiNotFoundException("Support agent not found"));
		if (!"SUPPORT_AGENT".equals(agent.getRole()) || !agent.isEnabled()) {
			throw new ConflictException("Ticket must be assigned to an enabled support agent");
		}
		Long previousAgentId = ticket.getAssignedAgent() == null ? null : ticket.getAssignedAgent().getId();
		ticket.assign(agent.getActor());
		tickets.save(ticket);
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("fromAgentId", previousAgentId);
		metadata.put("toAgentId", agent.getId());
		audit.record(auth, previousAgentId == null ? "SUPPORT_TICKET_ASSIGNED" : "SUPPORT_TICKET_REASSIGNED",
				"SUPPORT_TICKET", ticketId.toString(), metadata);
		return new AssignmentResponse(ticket.getId(), ticket.getStatus().name(),
				agent.getId(), ticket.getAssignedAt());
	}

	public record AssignmentRequest(@NotNull Long supportAgentId) {}
	public record AssignmentResponse(Long ticketId, String status, Long supportAgentId, Instant assignedAt) {}
	public record SupportAgent(Long id, String name, String email) {}
}
