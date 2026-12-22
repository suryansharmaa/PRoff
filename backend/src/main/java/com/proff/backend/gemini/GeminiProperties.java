package com.proff.backend.gemini;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("gemini.api")
record GeminiProperties(String key, @NotBlank String model) {
    // Spring Boot can print rejected field values in binding diagnostics.
    void validateKey() {
        if (key == null || key.isEmpty() || key.contains("${")
                || key.chars().anyMatch(c -> c < '!' || c > '~')) {
            throw new IllegalStateException("Gemini API key is missing or invalid");
        }
    }

    @Override
    public String toString() {
        return "GeminiProperties[model=" + model + "]";
    }
}
