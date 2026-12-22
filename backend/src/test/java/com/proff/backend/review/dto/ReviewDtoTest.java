package com.proff.backend.review.dto;

import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReviewDtoTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void readsRequestAndPreservesSourceFormatting() {
        var request = mapper.readValue("""
                {"language":"java","code":"int sum() {\\n    return 1 + 2;\\n}\\n"}
                """, ReviewRequest.class);

        assertThat(request.language()).isEqualTo("java");
        assertThat(request.code()).isEqualTo("int sum() {\n    return 1 + 2;\n}\n");
    }

    @Test
    void excludesSubmittedCodeFromRequestToString() {
        var request = new ReviewRequest("java", "int privateValue = 42;");

        assertThat(request.toString()).doesNotContain("privateValue");
    }

    @Test
    void writesReviewWithLineSpecificAndGeneralFindings() {
        var response = new ReviewResponse("Two issues found.", List.of(
                new ReviewFinding("Zero divisor", Severity.MEDIUM, FindingCategory.BUG, 2,
                        "Division by zero throws an exception.", "Check the divisor first."),
                new ReviewFinding("Repeated logic", Severity.LOW, FindingCategory.MAINTAINABILITY, null,
                        "Several methods repeat the same check.", "Extract the check into a method.")
        ));

        var expected = mapper.readTree("""
                {
                  "summary": "Two issues found.",
                  "findings": [
                    {
                      "title": "Zero divisor",
                      "severity": "MEDIUM",
                      "category": "BUG",
                      "lineNumber": 2,
                      "explanation": "Division by zero throws an exception.",
                      "suggestedFix": "Check the divisor first."
                    },
                    {
                      "title": "Repeated logic",
                      "severity": "LOW",
                      "category": "MAINTAINABILITY",
                      "lineNumber": null,
                      "explanation": "Several methods repeat the same check.",
                      "suggestedFix": "Extract the check into a method."
                    }
                  ]
                }
                """);

        assertThat(mapper.readTree(mapper.writeValueAsString(response))).isEqualTo(expected);
    }

    @Test
    void writesEmptyFindingsAsAnArray() {
        var response = new ReviewResponse("No issues found.", List.of());
        var expected = mapper.readTree("""
                {"summary":"No issues found.","findings":[]}
                """);

        assertThat(mapper.readTree(mapper.writeValueAsString(response))).isEqualTo(expected);
    }

    @Test
    void rejectsUnknownEnumNames() {
        assertThrows(InvalidFormatException.class, () -> mapper.readValue("\"URGENT\"", Severity.class));
        assertThrows(InvalidFormatException.class, () -> mapper.readValue("\"UNKNOWN\"", FindingCategory.class));
    }
}
