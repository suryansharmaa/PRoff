package com.proff.backend.exception;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

import com.proff.backend.gemini.GeminiException;
import com.proff.backend.review.InvalidReviewRequestException;
import com.proff.backend.review.InvalidReviewResponseException;
import com.proff.backend.review.ReviewRateLimitExceededException;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String INTERNAL_DETAIL = "An unexpected error occurred. Please try again later.";

    @Override
    protected @Nullable ResponseEntity<Object> handleHttpRequestMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // The default implementation logs the exception message.
        return handleExceptionInternal(ex, null, headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (request instanceof ServletWebRequest servletRequest) {
            HttpServletResponse response = servletRequest.getResponse();
            if (response != null && response.isCommitted()) {
                return null;
            }
        }

        // Framework error details can include rejected values or diagnostic text.
        ProblemDetail problem;
        if (ex instanceof MethodArgumentNotValidException validation) {
            problem = createProblem(status, "VALIDATION_FAILED", "One or more request fields are invalid.");
            problem.setProperty("errors", validationErrors(validation));
        } else if (ex instanceof HttpMessageNotReadableException) {
            problem = createProblem(status, "INVALID_REQUEST_BODY",
                    "Provide a valid JSON request body with language and code fields.");
        } else {
            problem = switch (status.value()) {
                case 401 -> createProblem(status, "UNAUTHORIZED", "Sign in again to reconnect GitHub.");
                case 502 -> createProblem(status, "UPSTREAM_ERROR", "The external service is unavailable. Check access and try again later.");
                case 404 -> createProblem(status, "NOT_FOUND", "The requested resource was not found.");
                case 405 -> createProblem(status, "METHOD_NOT_ALLOWED",
                        "The HTTP method is not supported for this endpoint.");
                case 406 -> createProblem(status, "NOT_ACCEPTABLE", "Request a response in application/json format.");
                case 415 -> createProblem(status, "UNSUPPORTED_MEDIA_TYPE",
                        "Send the request body with Content-Type application/json.");
                default -> status.is5xxServerError()
                        ? createProblem(status, "INTERNAL_ERROR", INTERNAL_DETAIL)
                        : createProblem(status, "REQUEST_ERROR", "The request could not be processed.");
            };
        }
        return ResponseEntity.status(status).headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private Map<String, String> validationErrors(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (var error : ex.getBindingResult().getFieldErrors()) {
            String field = error.getField();
            if (!field.equals("language") && !field.equals("code")) {
                continue;
            }

            // A blank value can also exceed the size limit. Required always takes priority.
            String required = field.equals("language") ? "Language is required." : "Code is required.";
            if ("NotBlank".equals(error.getCode())) {
                errors.put(field, required);
            } else if ("Size".equals(error.getCode()) && !required.equals(errors.get(field))) {
                errors.put(field, field.equals("language")
                        ? "Language must not exceed 50 characters." : "Code must not exceed 10000 characters.");
            } else {
                errors.putIfAbsent(field, "Invalid value.");
            }
        }
        return errors;
    }

    @ExceptionHandler(InvalidReviewRequestException.class)
    public ResponseEntity<Object> handleInvalidReviewRequest() {
        return problemResponse(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_REQUEST",
                "Check the review input and submit a smaller code snippet.");
    }

    @ExceptionHandler(InvalidReviewResponseException.class)
    public ResponseEntity<Object> handleInvalidReviewResponse() {
        return problemResponse(HttpStatus.BAD_GATEWAY, "INVALID_REVIEW_RESPONSE",
                "The generated review could not be validated. Please try again later.");
    }

    @ExceptionHandler(ReviewRateLimitExceededException.class)
    public ResponseEntity<Object> handleRateLimitExceeded(ReviewRateLimitExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1L, ex.getRetryAfterSeconds())))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(createProblem(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                        "Too many review requests. Please try again later."));
    }

    @ExceptionHandler(GeminiException.class)
    public ResponseEntity<Object> handleGeminiException(GeminiException ex) {
        return switch (ex.getReason()) {
            case RATE_LIMITED -> problemResponse(HttpStatus.SERVICE_UNAVAILABLE, "AI_RATE_LIMITED",
                    "The AI review quota has been reached. Please try again later.");
            case TIMEOUT -> problemResponse(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT",
                    "The AI review service did not respond in time. Please try again later.");
            case NETWORK_ERROR -> problemResponse(HttpStatus.SERVICE_UNAVAILABLE, "AI_NETWORK_ERROR",
                    "The AI review service is temporarily unreachable. Please try again later.");
            case API_ERROR -> problemResponse(HttpStatus.BAD_GATEWAY, "AI_API_ERROR",
                    "The AI review service could not complete the request. Please try again later.");
            case INVALID_RESPONSE -> problemResponse(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "The AI review service returned an invalid response. Please try again later.");
        };
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpectedException() {
        log.error("Unexpected failure while processing an API request.");
        return problemResponse(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", INTERNAL_DETAIL);
    }

    private ResponseEntity<Object> problemResponse(HttpStatus status, String code, String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(createProblem(status, code, detail));
    }

    private ProblemDetail createProblem(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", code);
        return problem;
    }
}
