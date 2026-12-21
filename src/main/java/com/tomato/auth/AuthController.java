package com.tomato.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.tomato.auth.dto.AuthResponse;
import com.tomato.auth.dto.RegisterRequest;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
	private final AuthService authService;

	public AuthController(AuthService authService) {
		this.authService = authService;
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public RegistrationResponse register(@Valid @RequestBody RegisterRequest request) {
		return new RegistrationResponse(authService.registerCustomer(request), request.username(), "CUSTOMER");
	}

	@PostMapping("/login")
	public AuthResponse login(@Valid @RequestBody LoginRequest request) {
		return authService.login(request.username(), request.password());
	}

	public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
	public record RegistrationResponse(Long id, String username, String role) {}
}
