package com.tomato.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class JwtRoleAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

	private static final Set<String> SUPPORTED_ROLES = Set.of("CUSTOMER", "RESTAURANT", "RIDER", "SUPPORT_AGENT", "ADMIN");

	@Override
	public Collection<GrantedAuthority> convert(Jwt jwt) {
		Object claim = jwt.getClaims().get("roles");
		if (!(claim instanceof List<?> roles) || roles.isEmpty()) {
			throw new BadCredentialsException("JWT roles claim must be a non-empty array of supported role strings");
		}

		Set<String> validatedRoles = new LinkedHashSet<>();
		for (Object role : roles) {
			if (!(role instanceof String roleName) || !SUPPORTED_ROLES.contains(roleName)) {
				throw new BadCredentialsException("JWT roles claim contains an unsupported role");
			}
			validatedRoles.add(roleName);
		}

		return validatedRoles.stream()
				.map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
				.toList();
	}
}