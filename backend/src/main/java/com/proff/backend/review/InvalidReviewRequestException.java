package com.proff.backend.review;

public class InvalidReviewRequestException extends RuntimeException {
    InvalidReviewRequestException(String message) {
        super(message);
    }
}
