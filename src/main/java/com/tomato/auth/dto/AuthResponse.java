package com.tomato.auth.dto;

public record AuthResponse(String accessToken, String tokenType, long expiresInSeconds) {}
