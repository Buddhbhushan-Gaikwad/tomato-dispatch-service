package com.tomato.admin;

import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.admin.entity.AdminAuditLog;
import com.tomato.admin.repository.AdminAuditLogRepository;
import com.tomato.common.exception.ApiNotFoundException;
import com.tomato.user.repository.ActorIdentityRepository;

@Service
public class AdminAuditService {
	private final AdminAuditLogRepository logs;
	private final ActorIdentityRepository actors;
	private final ObjectMapper objectMapper;

	public AdminAuditService(AdminAuditLogRepository logs, ActorIdentityRepository actors,
			ObjectMapper objectMapper) {
		this.logs = logs;
		this.actors = actors;
		this.objectMapper = objectMapper;
	}

	@Transactional
	public void record(Authentication authentication, String actionType, String targetType,
			String targetId, Map<String, ?> metadata) {
		String subject = authentication.getPrincipal() instanceof Jwt jwt
				? jwt.getSubject() : authentication.getName();
		var actor = actors.findBySubject(subject)
				.orElseThrow(() -> new ApiNotFoundException("Acting user not found"));
		try {
			logs.save(new AdminAuditLog(actor, actionType, targetType, targetId,
					objectMapper.writeValueAsString(metadata)));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Could not serialize audit metadata", e);
		}
	}
}
