package com.proff.backend.review;

public class InvalidReviewResponseException extends RuntimeException {
    public InvalidReviewResponseException() {
        super("Invalid AI review response");
    }
}
