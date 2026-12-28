package com.proff.backend.review;

public class ReviewRateLimitExceededException extends RuntimeException {
    private final long retryAfterSeconds;

    public ReviewRateLimitExceededException(long retryAfterSeconds) {
        super("Review rate limit exceeded");
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
