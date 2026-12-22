package com.tomato.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.tomato.security.JwtRoleAuthoritiesConverter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

	public static final String CUSTOMER_AUTHORITY = "ROLE_CUSTOMER";
	public static final String RESTAURANT_AUTHORITY = "ROLE_RESTAURANT";
	public static final String RIDER_AUTHORITY = "ROLE_RIDER";
	public static final String SUPPORT_AGENT_AUTHORITY = "ROLE_SUPPORT_AGENT";
	public static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

	public static final String[] PUBLIC_ENDPOINTS = {
			"/api/auth/login", "/api/auth/register", "/api/payments/webhook",
			"/api/restaurants/applications", "/api/riders/applications",
			"/api/eval/actors",
			"/docs", "/docs/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
			"/actuator/health"
	};

	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter(JwtRoleAuthoritiesConverter authoritiesConverter) {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
		return converter;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter)
			throws Exception {
		return http
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers(PUBLIC_ENDPOINTS).permitAll()
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
				.build();
	}
}