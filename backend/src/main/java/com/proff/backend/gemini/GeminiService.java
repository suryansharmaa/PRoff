package com.proff.backend.gemini;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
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
    private static final Logger log = LoggerFactory.getLogger(GeminiService.class);
    private static final int MAX_JSON_OUTPUT_TOKENS = 4096;
    private static final String JSON_THINKING_LEVEL = "medium";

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
        var config = new GeminiRequest.GenerationConfig(MAX_JSON_OUTPUT_TOKENS, JSON_THINKING_LEVEL);
        return execute(new GeminiRequest(model, prompt, false, format, config));
    }

    private void validatePrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Prompt must not be blank");
        }
    }

    private String execute(GeminiRequest geminiRequest) {
        var diagnostics = new RequestDiagnostics();
        long start = System.nanoTime();
        try {
            String text = send(geminiRequest, diagnostics);
            diagnostics.success = true;
            return text;
        } catch (GeminiException ex) {
            diagnostics.reason = ex.getReason();
            throw ex;
        } finally {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            logRequest(geminiRequest, diagnostics, durationMs);
        }
    }

    private String send(GeminiRequest geminiRequest, RequestDiagnostics diagnostics) {
        try {
            GeminiResponse response = client.post()
                    .uri("/v1/interactions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(geminiRequest)
                    .retrieve()
                    .onStatus(status -> true, (request, result) -> {
                        var code = result.getStatusCode();
                        int status = code.value();
                        if (status >= 100 && status <= 599) {
                            diagnostics.httpStatus = status;
                        }
                        if (code.is2xxSuccessful()) {
                            return;
                        }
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
            diagnostics.response = response;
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

    private static class RequestDiagnostics {
        Integer httpStatus;
        GeminiResponse response;
        boolean success;
        GeminiException.Reason reason;
    }

    private void logRequest(GeminiRequest request, RequestDiagnostics diagnostics, long durationMs) {
        try {
            var response = diagnostics.response;
            String failureReason = diagnostics.reason == null ? "UNEXPECTED" : diagnostics.reason.name();
            log.atLevel(diagnostics.success ? Level.INFO : Level.WARN).log(
                    "Gemini request model={} mode={} outcome={} httpStatus={} interactionStatus={} durationMs={} "
                            + "inputTokens={} outputTokens={} thoughtTokens={} totalTokens={} reason={}",
                    switch (model) {
                        case "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite" -> model;
                        case null, default -> "unknown";
                    },
                    request.responseFormat() == null ? "TEXT" : "JSON",
                    diagnostics.success ? "SUCCESS" : "FAILURE",
                    numberOrNa(diagnostics.httpStatus), safeStatus(response), durationMs,
                    numberOrNa(response == null ? null : response.inputTokens()),
                    numberOrNa(response == null ? null : response.outputTokens()),
                    numberOrNa(response == null ? null : response.thoughtTokens()),
                    numberOrNa(response == null ? null : response.totalTokens()),
                    diagnostics.success ? "na" : failureReason);
        } catch (RuntimeException ignored) {
            // Diagnostics must never replace a generation result or its original failure.
        }
    }

    private static String numberOrNa(Integer value) {
        return value == null ? "na" : value.toString();
    }

    private static String safeStatus(GeminiResponse response) {
        if (response == null || response.status() == null) {
            return "na";
        }
        return switch (response.status()) {
            case "completed", "failed", "cancelled", "incomplete", "in_progress",
                    "requires_action", "requires_continuation" -> response.status();
            default -> "unknown";
        };
    }
}
