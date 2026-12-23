package com.proff.backend.review;

import com.proff.backend.gemini.GeminiService;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.ReviewResponse;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

@Service
public class ReviewService {
    private static final int MAX_PROMPT_LENGTH = 25_000;

    private final Validator validator;
    private final ReviewPromptBuilder promptBuilder;
    private final ReviewResponseSchema responseSchema;
    private final GeminiService geminiService;
    private final ReviewResponseParser responseParser;

    public ReviewService(Validator validator, ReviewPromptBuilder promptBuilder,
                         ReviewResponseSchema responseSchema, GeminiService geminiService,
                         ReviewResponseParser responseParser) {
        this.validator = validator;
        this.promptBuilder = promptBuilder;
        this.responseSchema = responseSchema;
        this.geminiService = geminiService;
        this.responseParser = responseParser;
    }

    public ReviewResponse review(ReviewRequest request) {
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new InvalidReviewRequestException("Invalid review request.");
        }

        String prompt;
        try {
            prompt = promptBuilder.build(request);
        } catch (JacksonException ex) {
            // Serialization diagnostics can contain submitted source.
            throw new IllegalStateException("Failed to build review prompt.");
        }

        if (prompt.length() > MAX_PROMPT_LENGTH) {
            throw new InvalidReviewRequestException("Review input is too large. Submit a smaller code snippet.");
        }

        var schema = responseSchema.build();
        String rawResponse = geminiService.generateJson(prompt, schema);
        return responseParser.parse(rawResponse, request.code());
    }
}
