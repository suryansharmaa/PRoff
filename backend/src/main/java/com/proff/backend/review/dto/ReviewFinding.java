package com.proff.backend.review.dto;

public record ReviewFinding(
        String title,
        Severity severity,
        FindingCategory category,
        Integer lineNumber,
        String explanation,
        String suggestedFix
) {
}
