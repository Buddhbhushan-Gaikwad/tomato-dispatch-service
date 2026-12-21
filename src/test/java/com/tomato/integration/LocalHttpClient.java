package com.tomato.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

final class LocalHttpClient {
	private final HttpClient client = HttpClient.newHttpClient();
	private final ObjectMapper objectMapper;
	private final String baseUrl;

	LocalHttpClient(ObjectMapper objectMapper, int port) {
		this.objectMapper = objectMapper;
		this.baseUrl = "http://localhost:" + port;
	}

	Response send(String method, String path, String token, Object body) {
		return send(method, path, token, body, Map.of());
	}

	Response send(String method, String path, String token, Object body, Map<String, String> extraHeaders) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
					.header("Accept", "application/json");
			if (token != null) builder.header("Authorization", "Bearer " + token);
			extraHeaders.forEach(builder::header);
			HttpRequest.BodyPublisher publisher;
			if (body == null) {
				publisher = HttpRequest.BodyPublishers.noBody();
			} else if (body instanceof String stringBody) {
				builder.header("Content-Type", "application/json");
				publisher = HttpRequest.BodyPublishers.ofString(stringBody);
			} else {
				builder.header("Content-Type", "application/json");
				publisher = HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body));
			}
			HttpResponse<String> response = client.send(builder.method(method, publisher).build(),
					HttpResponse.BodyHandlers.ofString());
			Object responseBody = response.body().isBlank() ? Map.of()
					: objectMapper.readValue(response.body(), Object.class);
			return new Response(response.statusCode(), responseBody, response.body());
		} catch (Exception e) {
			throw new IllegalStateException("Local HTTP request failed: " + method + " " + path, e);
		}
	}

	record Response(int status, Object parsedBody, String rawBody) {
		org.springframework.http.HttpStatus getStatusCode() {
			return org.springframework.http.HttpStatus.valueOf(status);
		}
		@SuppressWarnings("unchecked")
		Map<String, Object> getBody() { return (Map<String, Object>) parsedBody; }
		@SuppressWarnings("unchecked")
		Map<String, Object> body() { return (Map<String, Object>) parsedBody; }
	}
}
