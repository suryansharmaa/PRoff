package com.proff.backend.gemini;

import java.util.List;

import static com.proff.backend.gemini.GeminiException.Reason.*;

record GeminiResponse(String status, List<Step> steps) {
    record Step(String type, List<Content> content) {
    }

    record Content(String type, String text) {
    }

    String generatedText() {
        switch (status) {
            case "completed" -> {
                if (steps == null || steps.isEmpty()) {
                    throw new GeminiException(INVALID_RESPONSE);
                }
            }
            case "failed", "cancelled", "incomplete", "in_progress", "requires_action", "requires_continuation" ->
                    throw new GeminiException(API_ERROR);
            case null, default -> throw new GeminiException(INVALID_RESPONSE);
        }

        var output = new StringBuilder();
        for (Step step : steps) {
            if (step == null || step.type() == null || step.type().isBlank()) {
                throw new GeminiException(INVALID_RESPONSE);
            }
            if (!"model_output".equals(step.type())) {
                continue;
            }
            if (step.content() == null || step.content().isEmpty()) {
                throw new GeminiException(INVALID_RESPONSE);
            }
            for (Content part : step.content()) {
                if (part == null || part.type() == null || part.type().isBlank()) {
                    throw new GeminiException(INVALID_RESPONSE);
                }
                if (!"text".equals(part.type())) {
                    continue;
                }
                if (part.text() == null) {
                    throw new GeminiException(INVALID_RESPONSE);
                }
                output.append(part.text());
            }
        }
        String text = output.toString();
        if (text.isBlank()) {
            throw new GeminiException(INVALID_RESPONSE);
        }
        return text;
    }
}
