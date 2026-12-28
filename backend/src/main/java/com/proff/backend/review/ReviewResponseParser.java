package com.proff.backend.review;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.ReviewFinding;
import com.proff.backend.review.dto.ReviewResponse;
import com.proff.backend.review.dto.Severity;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

@Component
public class ReviewResponseParser {
    private static final int MAX_RESPONSE_LENGTH = 65_536;
    private static final Set<String> RESPONSE_FIELDS = Set.of("summary", "findings");
    private static final Set<String> FINDING_FIELDS = Set.of(
            "title", "severity", "category", "lineNumber", "explanation", "suggestedFix");

    private final ObjectReader reader;

    public ReviewResponseParser(ObjectMapper objectMapper) {
        this.reader = objectMapper.reader()
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public ReviewResponse parse(String rawResponse, String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            throw new IllegalArgumentException("Source code is required");
        }
        if (rawResponse == null || rawResponse.length() > MAX_RESPONSE_LENGTH || rawResponse.isBlank()) {
            throw new InvalidReviewResponseException();
        }

        JsonNode root;
        try {
            root = reader.readTree(rawResponse);
        } catch (JacksonException ex) {
            // Jackson diagnostics can include untrusted response content.
            throw new InvalidReviewResponseException();
        }

        requireExactFields(root, RESPONSE_FIELDS);
        String summary = requireNonBlankString(root.get("summary"));
        JsonNode findings = root.get("findings");
        if (!findings.isArray()) {
            throw new InvalidReviewResponseException();
        }

        long lineCount = sourceCode.lines().count();
        var validated = new ArrayList<ReviewFinding>();
        for (JsonNode finding : findings) {
            validated.add(parseFinding(finding, lineCount));
        }
        return new ReviewResponse(summary, List.copyOf(validated));
    }

    private ReviewFinding parseFinding(JsonNode finding, long lineCount) {
        requireExactFields(finding, FINDING_FIELDS);
        String title = requireNonBlankString(finding.get("title"));
        String severity = requireNonBlankString(finding.get("severity"));
        String category = requireNonBlankString(finding.get("category"));
        Integer lineNumber = parseLineNumber(finding.get("lineNumber"), lineCount);
        String explanation = requireNonBlankString(finding.get("explanation"));
        String suggestedFix = requireNonBlankString(finding.get("suggestedFix"));

        try {
            return new ReviewFinding(title, Severity.valueOf(severity), FindingCategory.valueOf(category),
                    lineNumber, explanation, suggestedFix);
        } catch (IllegalArgumentException ex) {
            throw new InvalidReviewResponseException();
        }
    }

    private void requireExactFields(JsonNode node, Set<String> fields) {
        if (!node.isObject() || node.size() != fields.size() || !fields.containsAll(node.propertyNames())) {
            throw new InvalidReviewResponseException();
        }
    }

    private String requireNonBlankString(JsonNode node) {
        if (!node.isString() || node.stringValue().isBlank()) {
            throw new InvalidReviewResponseException();
        }
        return node.stringValue();
    }

    private Integer parseLineNumber(JsonNode node, long lineCount) {
        if (node.isNull()) {
            return null;
        }
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            throw new InvalidReviewResponseException();
        }
        int line = node.intValue();
        if (line < 1 || line > lineCount) {
            throw new InvalidReviewResponseException();
        }
        return line;
    }
}
