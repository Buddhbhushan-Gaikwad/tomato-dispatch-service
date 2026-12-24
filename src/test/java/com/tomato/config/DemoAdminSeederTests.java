package com.tomato.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DemoAdminSeederTests {
	private static final String EMAIL = "admin-demo@example.com";
	private static final String PASSWORD = "TomatoAdmin@123";
	private static final String NAME = "Demo Administrator";

	@Autowired
	private DemoAdminSeeder seeder;

	@Autowired
	private ActorIdentityRepository actors;

	@Autowired
	private AccountCredentialRepository credentials;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private Environment environment;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private EntityManager entityManager;

	@Test
	void createsEnabledAdminWithBcryptAndMatchingIdentityIdWhenMissing() {
		AccountCredential existing = credentials.findByUsernameIgnoreCase(EMAIL).orElseThrow();
		Long originalActorId = existing.getId();
		credentials.delete(existing);
		credentials.flush();
		actors.deleteById(originalActorId);
		actors.flush();

		seeder.run(emptyArguments());

		ActorIdentity actor = actors.findBySubject(EMAIL).orElseThrow();
		AccountCredential credential = credentials.findByUsernameIgnoreCase(EMAIL).orElseThrow();
		assertEquals(EMAIL, actor.getSubject());
		assertEquals(EMAIL, credential.getUsername());
		assertEquals(NAME, actor.getDisplayName());
		assertEquals(actor.getId(), credential.getId());
		assertEquals("ADMIN", credential.getRole());
		assertTrue(credential.isEnabled());
		assertNotEquals(PASSWORD, credential.getPasswordHash());
		assertTrue(passwordEncoder.matches(PASSWORD, credential.getPasswordHash()));
		assertNotNull(credential.getPasswordHash());
	}

	@Test
	void skipsExistingAdminWithoutChangingItsPassword() {
		Long originalAccountId = credentials.findByUsernameIgnoreCase(EMAIL).orElseThrow().getId();
		String existingHash = passwordEncoder.encode("ExistingAdminPassword!234");
		jdbcTemplate.update("update account_credential set password_hash = ? where username = ?", existingHash, EMAIL);
		entityManager.clear();

		seeder.run(emptyArguments());

		entityManager.clear();
		AccountCredential credential = credentials.findByUsernameIgnoreCase(EMAIL).orElseThrow();
		assertEquals(originalAccountId, credential.getId());
		assertEquals(existingHash, credential.getPasswordHash());
		assertTrue(passwordEncoder.matches("ExistingAdminPassword!234", credential.getPasswordHash()));
	}

	@Test
	void runsOutsideTheLocalProfile() {
		assertTrue(environment.acceptsProfiles(Profiles.of("test")));
		assertFalse(environment.acceptsProfiles(Profiles.of("local")));
		assertTrue(actors.findBySubject(EMAIL).isPresent());
	}

	private ApplicationArguments emptyArguments() {
		return new DefaultApplicationArguments(new String[0]);
	}
}