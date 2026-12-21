package com.tomato.ai.provider;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ConfiguredAiProvider implements AiProvider {
	private final String provider;
	private final String geminiKey;
	private final String openAiKey;
	private final String model;
	private final long timeoutSeconds;
	private final ObjectMapper mapper;
	private final HttpClient client;

	public ConfiguredAiProvider(
			@Value("${tomato.ai.provider:gemini}") String provider,
			@Value("${tomato.ai.gemini-api-key:}") String geminiKey,
			@Value("${tomato.ai.openai-api-key:}") String openAiKey,
			@Value("${tomato.ai.model:gemini-2.5-flash}") String model,
			@Value("${tomato.ai.timeout-seconds:15}") long timeoutSeconds,
			ObjectMapper mapper) {
		this.provider = provider.toLowerCase(java.util.Locale.ROOT);
		this.geminiKey = geminiKey;
		this.openAiKey = openAiKey;
		this.model = model;
		this.timeoutSeconds = timeoutSeconds;
		this.mapper = mapper;
		this.client = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(timeoutSeconds))
				.build();
		if (!this.provider.equals("gemini") && !this.provider.equals("openai")) {
			throw new IllegalArgumentException("tomato.ai.provider must be gemini or openai");
		}
	}

	@Override
	public String providerName() {
		return provider;
	}

	@Override
	public String chat(String systemPrompt, String userMessage) {
		String key = provider.equals("gemini") ? geminiKey : openAiKey;
		if (key == null || key.isBlank()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"AI provider is selected but its API key is not configured");
		}
		try {
			if (provider.equals("gemini")) return gemini(systemPrompt, userMessage, key);
			return openAi(systemPrompt, userMessage, key);
		} catch (ResponseStatusException e) {
			throw e;
		} catch (Exception e) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"AI provider request failed or timed out");
		}
	}

	private String gemini(String systemPrompt, String userMessage, String key) throws Exception {
		String url = "https://generativelanguage.googleapis.com/v1beta/models/"
				+ URLEncoder.encode(model, StandardCharsets.UTF_8)
				+ ":generateContent?key=" + URLEncoder.encode(key, StandardCharsets.UTF_8);
		Map<String, Object> body = Map.of(
				"system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
				"contents", List.of(Map.of("parts", List.of(Map.of("text", userMessage)))));
		JsonNode response = send(url, null, body);
		String text = response.path("candidates").path(0).path("content").path("parts")
				.path(0).path("text").asText("");
		if (text.isBlank()) throw new ResponseStatusException(
				HttpStatus.SERVICE_UNAVAILABLE, "AI provider returned no response");
		return text;
	}

	private String openAi(String systemPrompt, String userMessage, String key) throws Exception {
		Map<String, Object> body = Map.of(
				"model", model,
				"messages", List.of(
						Map.of("role", "system", "content", systemPrompt),
						Map.of("role", "user", "content", userMessage)));
		JsonNode response = send("https://api.openai.com/v1/chat/completions", key, body);
		String text = response.path("choices").path(0).path("message").path("content").asText("");
		if (text.isBlank()) throw new ResponseStatusException(
				HttpStatus.SERVICE_UNAVAILABLE, "AI provider returned no response");
		return text;
	}

	private JsonNode send(String url, String bearer, Map<String, Object> body) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(timeoutSeconds))
				.header("Content-Type", "application/json");
		if (bearer != null) request.header("Authorization", "Bearer " + bearer);
		request.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
		HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"AI provider rejected the request (HTTP " + response.statusCode() + ")");
		}
		return mapper.readTree(response.body());
	}
}
