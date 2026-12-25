package com.tomato.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tomato.security.JwtRoleAuthoritiesConverter;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({SecurityConfigTests.TestJwtDecoderConfiguration.class, SecurityConfigTests.AuthenticationProbeController.class})
class SecurityConfigTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtRoleAuthoritiesConverter authoritiesConverter;

	@Test
	void rejectsRequestsWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/test/authenticated"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void exposesHealthCheckWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()));
	}

	@Test
	void convertsOnlySupportedRoleClaimsToRoleAuthorities() {
		Jwt jwt = Jwt.withTokenValue("token")
				.header("alg", "none")
				.claim("roles", List.of("CUSTOMER", "RESTAURANT", "RIDER", "SUPPORT_AGENT", "ADMIN"))
				.build();

		Collection<GrantedAuthority> authorities = authoritiesConverter.convert(jwt);

		assertEquals(Set.of("ROLE_CUSTOMER", "ROLE_RESTAURANT", "ROLE_RIDER", "ROLE_SUPPORT_AGENT", "ROLE_ADMIN"),
				authorities.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet()));
	}

	@Test
	void rejectsMissingEmptyMalformedAndUnsupportedRoleClaims() {
		assertRejected(Jwt.withTokenValue("missing").header("alg", "none").claim("sub", "test").build());
		assertRejected(jwtWithRoles(List.of()));
		assertRejected(jwtWithRoles("CUSTOMER"));
		assertRejected(jwtWithRoles(List.of("customer")));
		assertRejected(jwtWithRoles(List.of("CUSTOMER", "UNKNOWN")));
		assertRejected(jwtWithRoles(List.of(1)));
	}

	@Test
	void allowsRequestsWithAValidBearerJwtAndEnforcesItsRole() throws Exception {
		mockMvc.perform(get("/test/customer").header("Authorization", "Bearer valid-token"))
				.andExpect(status().isOk())
				.andExpect(content().string("customer"));
	}

	@Test
	void rejectsBearerJwtWithoutTheRequiredRolesClaim() throws Exception {
		mockMvc.perform(get("/test/authenticated").header("Authorization", "Bearer missing-roles"))
				.andExpect(status().isUnauthorized());
	}

	private Jwt jwtWithRoles(Object roles) {
		return Jwt.withTokenValue("token")
				.header("alg", "none")
				.claim("roles", roles)
				.build();
	}

	private void assertRejected(Jwt jwt) {
		assertThrows(BadCredentialsException.class, () -> authoritiesConverter.convert(jwt));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class TestJwtDecoderConfiguration {

		@Bean("testJwtDecoder")
		@Primary
		JwtDecoder jwtDecoder() {
			return token -> {
				Jwt.Builder builder = Jwt.withTokenValue(token)
						.header("alg", "none")
						.claim("sub", "test-customer");
				if (!"missing-roles".equals(token)) {
					builder.claim("roles", List.of("CUSTOMER"));
				}
				return builder.build();
			};
		}
	}

	@RestController
	static class AuthenticationProbeController {

		@GetMapping("/test/authenticated")
		String authenticated() {
			return "authenticated";
		}

		@PreAuthorize("hasRole('CUSTOMER')")
		@GetMapping("/test/customer")
		String customer() {
			return "customer";
		}
	}
}