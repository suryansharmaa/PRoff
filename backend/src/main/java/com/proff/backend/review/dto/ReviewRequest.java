package com.proff.backend.review.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using = ReviewRequestDeserializer.class)
public record ReviewRequest(
        @NotBlank(message = "Language is required.")
        @Size(max = 50, message = "Language must not exceed {max} characters.")
        String language,

        @NotBlank(message = "Code is required.")
        @Size(max = 10_000, message = "Code must not exceed {max} characters.")
        String code
) {
    @Override
    public String toString() {
        return "ReviewRequest[code=REDACTED]";
    }
}
