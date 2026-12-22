package com.proff.backend.review.dto;

public record ReviewRequest(
        String language,
        String code
) {
    @Override
    public String toString() {
        return "ReviewRequest[code=REDACTED]";
    }
}
