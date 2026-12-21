package com.tomato.user.service;

import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;

@Service
public class AccountProvisioningService {
	private final AccountCredentialRepository credentials;
	private final ActorIdentityRepository actors;
	private final PasswordEncoder passwordEncoder;

	public AccountProvisioningService(AccountCredentialRepository credentials,
			ActorIdentityRepository actors, PasswordEncoder passwordEncoder) {
		this.credentials = credentials;
		this.actors = actors;
		this.passwordEncoder = passwordEncoder;
	}

	@Transactional
	public AccountCredential create(String username, String role, String password,
			String displayName, String phone) {
		String normalized = username.trim().toLowerCase(Locale.ROOT);
		if (credentials.findByUsernameIgnoreCase(normalized).isPresent()
				|| actors.findBySubject(normalized).isPresent()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
		}
		ActorIdentity actor = actors.save(new ActorIdentity(normalized, displayName, phone));
		return credentials.save(new AccountCredential(actor, normalized,
				passwordEncoder.encode(password), role));
	}
}
