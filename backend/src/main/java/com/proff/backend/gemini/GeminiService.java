package com.proff.backend.gemini;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import static com.proff.backend.gemini.GeminiException.Reason.*;

@Service
public class GeminiService {
    private static final int MAX_JSON_OUTPUT_TOKENS = 4096;

    private final RestClient client;
    private final String model;

    GeminiService(@Qualifier("geminiRestClient") RestClient client, GeminiProperties properties) {
        this.client = client;
        this.model = properties.model();
    }

    public String generateText(String prompt) {
        validatePrompt(prompt);
        return execute(new GeminiRequest(model, prompt, false));
    }

    public String generateJson(String prompt, JsonNode schema) {
        validatePrompt(prompt);
        if (schema == null || !schema.isObject() || schema.isEmpty()) {
            throw new IllegalArgumentException("Schema must be a non-empty JSON object");
        }

        var format = new GeminiRequest.ResponseFormat("text", "application/json", schema);
        var config = new GeminiRequest.GenerationConfig(MAX_JSON_OUTPUT_TOKENS);
        return execute(new GeminiRequest(model, prompt, false, format, config));
    }

    private void validatePrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Prompt must not be blank");
        }
    }

    private String execute(GeminiRequest geminiRequest) {
        try {
            GeminiResponse response = client.post()
                    .uri("/v1/interactions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(geminiRequest)
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, result) -> {
                        int status = result.getStatusCode().value();
                        var reason = switch (status) {
                            case 429 -> RATE_LIMITED;
                            case 408, 504 -> TIMEOUT;
                            default -> API_ERROR;
                        };
                        throw new GeminiException(reason, status);
                    })
                    .body(GeminiResponse.class);
            if (response == null) {
                throw new GeminiException(INVALID_RESPONSE);
            }
            return response.generatedText();
        } catch (RestClientException ex) {
            // Spring can wrap I/O failures during response reading in a plain RestClientException.
            if (ex.contains(HttpTimeoutException.class) || ex.contains(SocketTimeoutException.class)
                    || ex.contains(TimeoutException.class)) {
                throw new GeminiException(TIMEOUT);
            }
            if (ex instanceof ResourceAccessException || ex.contains(IOException.class)) {
                throw new GeminiException(NETWORK_ERROR);
            }
            throw new GeminiException(INVALID_RESPONSE);
        }
    }
}
