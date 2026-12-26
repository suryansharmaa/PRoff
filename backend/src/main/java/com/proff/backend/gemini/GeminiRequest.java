package com.proff.backend.gemini;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

@JsonInclude(JsonInclude.Include.NON_NULL)
record GeminiRequest(
        String model,
        String input,
        boolean store,
        @JsonProperty("response_format") ResponseFormat responseFormat,
        @JsonProperty("generation_config") GenerationConfig generationConfig
) {
    GeminiRequest(String model, String input, boolean store) {
        this(model, input, store, null, null);
    }

    record ResponseFormat(String type, @JsonProperty("mime_type") String mimeType, JsonNode schema) {
    }

    record GenerationConfig(
            @JsonProperty("max_output_tokens") int maxOutputTokens,
            @JsonProperty("thinking_level") String thinkingLevel
    ) {
    }

    @Override
    public String toString() {
        return "GeminiRequest[model=" + model + ", store=" + store + "]";
    }
}
