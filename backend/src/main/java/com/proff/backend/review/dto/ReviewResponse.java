package com.proff.backend.review.dto;

import java.util.List;

public record ReviewResponse(
        String summary,
        List<ReviewFinding> findings
) {
}
