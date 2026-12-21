package com.tomato.auth;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.auth.dto.AuthResponse;
import com.tomato.auth.dto.RegisterRequest;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;

@Service
public class AuthService {
	private final AccountCredentialRepository credentials;
	private final ActorIdentityRepository actors;
	private final CustomerRepository customers;
	private final PasswordEncoder passwordEncoder;
	private final JwtEncoder jwtEncoder;
	private final String issuer;
	private final long expiryMinutes;

	public AuthService(AccountCredentialRepository credentials, ActorIdentityRepository actors,
			CustomerRepository customers, PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder,
			@org.springframework.beans.factory.annotation.Value("${tomato.jwt.issuer}") String issuer,
			@org.springframework.beans.factory.annotation.Value("${tomato.jwt.expiry-minutes}") long expiryMinutes) {
		this.credentials = credentials;
		this.actors = actors;
		this.customers = customers;
		this.passwordEncoder = passwordEncoder;
		this.jwtEncoder = jwtEncoder;
		this.issuer = issuer;
		this.expiryMinutes = expiryMinutes;
	}

	@Transactional
	public Long registerCustomer(RegisterRequest request) {
		String username = normalize(request.username());
		if (credentials.findByUsernameIgnoreCase(username).isPresent()
				|| actors.findBySubject(username).isPresent()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
		}
		ActorIdentity actor = actors.save(new ActorIdentity(username));
		customers.save(new Customer(actor));
		credentials.save(new AccountCredential(actor, username,
				passwordEncoder.encode(request.password()), "CUSTOMER"));
		return actor.getId();
	}

	@Transactional(readOnly = true)
	public AuthResponse login(String rawUsername, String password) {
		AccountCredential account = credentials.findByUsernameIgnoreCase(normalize(rawUsername))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password"));
		if (!passwordEncoder.matches(password, account.getPasswordHash())) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
		}
		if (!account.isEnabled()) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
		}
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(account.getActor().getSubject())
				.issuedAt(now)
				.expiresAt(now.plusSeconds(expiryMinutes * 60))
				.claim("roles", List.of(account.getRole()))
				.build();
		String token = jwtEncoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
		return new AuthResponse(token, "Bearer", expiryMinutes * 60);
	}

	private String normalize(String username) {
		return username.trim().toLowerCase(java.util.Locale.ROOT);
	}
}
