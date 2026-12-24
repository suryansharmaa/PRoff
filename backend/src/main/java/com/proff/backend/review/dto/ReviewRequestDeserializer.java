package com.proff.backend.review.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public final class ReviewRequestDeserializer extends ValueDeserializer<ReviewRequest> {
    @Override
    public ReviewRequest deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.START_OBJECT)) {
            return context.reportInputMismatch(ReviewRequest.class, "Expected a review object.");
        }

        String language = null;
        String code = null;
        // An explicit null still counts as an occurrence of the property.
        boolean seenLanguage = false;
        boolean seenCode = false;

        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (!parser.hasToken(JsonToken.PROPERTY_NAME)) {
                return context.reportInputMismatch(ReviewRequest.class, "Expected a review property.");
            }
            switch (parser.currentName()) {
                case "language" -> {
                    if (seenLanguage) {
                        return context.reportInputMismatch(ReviewRequest.class, "Duplicate language property.");
                    }
                    seenLanguage = true;
                    language = readStringOrNull(parser, context);
                }
                case "code" -> {
                    if (seenCode) {
                        return context.reportInputMismatch(ReviewRequest.class, "Duplicate code property.");
                    }
                    seenCode = true;
                    code = readStringOrNull(parser, context);
                }
                default -> {
                    return context.reportInputMismatch(ReviewRequest.class, "Unknown review property.");
                }
            }
        }
        return new ReviewRequest(language, code);
    }

    private String readStringOrNull(JsonParser parser, DeserializationContext context) {
        return switch (parser.nextToken()) {
            case VALUE_STRING -> parser.getString();
            case VALUE_NULL -> null;
            default -> context.reportInputMismatch(ReviewRequest.class, "Expected a string or null.");
        };
    }
}
