package com.tomato.ai.provider;

public interface AiProvider {
	String providerName();
	String chat(String systemPrompt, String userMessage);
}
