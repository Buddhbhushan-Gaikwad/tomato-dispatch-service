package com.tomato.config;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.service.AccountProvisioningService;

@Component
public class DemoAdminSeeder implements ApplicationRunner {
	private static final Logger log = LoggerFactory.getLogger(DemoAdminSeeder.class);

	private final ActorIdentityRepository actors;
	private final AccountProvisioningService accountProvisioningService;
	private final String email;
	private final String password;
	private final String name;
	private final String role;

	public DemoAdminSeeder(ActorIdentityRepository actors,
			AccountProvisioningService accountProvisioningService,
			@Value("${tomato.demo-admin.email}") String email,
			@Value("${tomato.demo-admin.password}") String password,
			@Value("${tomato.demo-admin.name}") String name,
			@Value("${tomato.demo-admin.role}") String role) {
		this.actors = actors;
		this.accountProvisioningService = accountProvisioningService;
		this.email = email.trim().toLowerCase(Locale.ROOT);
		this.password = password;
		this.name = name;
		this.role = role;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (actors.findBySubject(email).isPresent()) {
			log.info("Demo admin account already exists; skipping creation");
			return;
		}

		try {
			accountProvisioningService.create(email, role, password, name, null);
			log.info("Demo admin account created for {}", email);
		} catch (DataIntegrityViolationException exception) {
			if (!logIfIdentityAlreadyExists()) {
				throw exception;
			}
		} catch (ResponseStatusException exception) {
			if (!exception.getStatusCode().equals(HttpStatus.CONFLICT) || !logIfIdentityAlreadyExists()) {
				throw exception;
			}
		}
	}

	private boolean logIfIdentityAlreadyExists() {
		if (actors.findBySubject(email).isEmpty()) {
			return false;
		}
		log.info("Demo admin account already exists; skipping creation");
		return true;
	}
}