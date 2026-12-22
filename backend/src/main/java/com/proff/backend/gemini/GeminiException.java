package com.proff.backend.gemini;

public class GeminiException extends RuntimeException {
    public enum Reason {
        RATE_LIMITED, TIMEOUT, API_ERROR, NETWORK_ERROR, INVALID_RESPONSE
    }

    private final Reason reason;
    private final Integer statusCode;

    GeminiException(Reason reason) {
        this(reason, null);
    }

    GeminiException(Reason reason, Integer statusCode) {
        super("Gemini request failed: " + reason + (statusCode == null ? "" : " (HTTP " + statusCode + ")"));
        this.reason = reason;
        this.statusCode = statusCode;
    }

    public Reason getReason() {
        return reason;
    }

    public Integer getStatusCode() {
        return statusCode;
    }
}
