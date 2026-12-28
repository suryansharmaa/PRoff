package com.proff.backend.review;

import java.util.List;

import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.ReviewFinding;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.ReviewResponse;
import com.proff.backend.review.dto.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReviewResponseParserTest {
    private static final String EMPTY = "{\"summary\":\"OK\",\"findings\":[]}";
    private static final String FINDING = """
            {"title":"Risk","severity":"HIGH","category":"BUG","lineNumber":1,
             "explanation":"Why","suggestedFix":"Fix"}
            """;
    private static final String SOURCE = "private-source";
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ReviewResponseParser parser = new ReviewResponseParser(mapper);

    @Test
    void acceptsEmptyArrayAndPreservesTextAndFindingOrder() {
        assertThat(parser.parse(" \n" + EMPTY + "\t", SOURCE)).isEqualTo(new ReviewResponse("OK", List.of()));
        var specific = new ReviewFinding(" Risk ", Severity.HIGH, FindingCategory.BUG, 1,
                "Why\n\u03c0", "Use \"x\"");
        var general = new ReviewFinding("Other", Severity.LOW, FindingCategory.READABILITY, null,
                "Hard to read", "Rename it");
        var expected = new ReviewResponse(" Summary ", List.of(specific, general, specific));
        String json = mapper.writeValueAsString(expected);

        var result = parser.parse(json, SOURCE);

        assertThat(result).isEqualTo(expected);
        assertThrows(UnsupportedOperationException.class, () -> result.findings().clear());
    }

    @Test
    void acceptsReorderedFieldsAndAllDeclaredEnumNames() {
        for (Severity severity : Severity.values()) {
            for (FindingCategory category : FindingCategory.values()) {
                String json = """
                        {"findings":[{"lineNumber":null,"category":"%s","severity":"%s",
                        "suggestedFix":"Fix","title":"Risk","explanation":"Why"}],"summary":"OK"}
                        """.formatted(category.name(), severity.name());
                assertThat(parser.parse(json, SOURCE).findings()).containsExactly(
                        new ReviewFinding("Risk", severity, category, null, "Why", "Fix"));
            }
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \n\t", "null", "[]", "1", "false", "\"text\"", "{", "{bad}",
            "{\"summary\":\"OK\",\"findings\":[", "before " + EMPTY, EMPTY + " after",
            EMPTY + EMPTY, EMPTY + " null", "```json\n" + EMPTY + "\n```",
            "/*comment*/" + EMPTY, "{\"summary\":\"OK\",\"findings\":[],}",
            "{}", "{\"summary\":\"OK\"}", "{\"findings\":[]}",
            "{\"Summary\":\"OK\",\"findings\":[]}", "{\"summary\":\"OK\",\"findings\":[],\"extra\":0}",
            "{\"summary\":\"OK\",\"summary\":\"OK\",\"findings\":[]}",
            "{\"summary\":\"OK\",\"findings\":null,\"findings\":[]}"})
    void rejectsInvalidDocuments(String json) {
        assertInvalid(json, SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "true", "1", "\"text\"", "{}"})
    void requiresArrayForFindings(String value) {
        assertInvalid(EMPTY.replace("[]", value), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "false", "1", "\"text\"", "[]", "{}"})
    void rejectsInvalidEntriesEvenAmongValidFindings(String invalid) {
        assertInvalid(response(invalid), SOURCE);
        assertInvalid(response(invalid, FINDING), SOURCE);
        assertInvalid(response(FINDING, invalid), SOURCE);
        assertInvalid(response(FINDING, invalid, FINDING), SOURCE);
    }

    @Test
    void rejectsMissingUnexpectedAndDuplicateFindingProperties() {
        for (String field : mapper.readTree(FINDING).propertyNames()) {
            var finding = (ObjectNode) mapper.readTree(FINDING);
            var value = finding.remove(field);
            assertInvalid(response(finding.toString()), SOURCE);
            finding.set("unexpected", value);
            assertInvalid(response(finding.toString()), SOURCE);
        }
        assertInvalid(response(FINDING.replace("{", "{\"extra\":1,")), SOURCE);
        assertInvalid(response(FINDING.replace("{", "{\"title\":\"Risk\",")), SOURCE);
        assertInvalid(response(FINDING.replace("{", "{\"lineNumber\":null,")), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "true", "[]", "{}", "\"\"", "\"  \"", "\"\\t\\n\"", "\"\u2003\""})
    void rejectsBlankAndNonStringFields(String value) {
        assertInvalid(EMPTY.replace("\"OK\"", value), SOURCE);
        for (String field : List.of("title", "explanation", "suggestedFix", "severity", "category")) {
            var finding = (ObjectNode) mapper.readTree(FINDING);
            finding.set(field, mapper.readTree(value));
            assertInvalid(response(finding.toString()), SOURCE);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"private-response", "high", "High", " HIGH", "HIGH ", "0"})
    void rejectsInvalidSeverity(String value) {
        assertInvalid(response(FINDING.replace("HIGH", value)), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"private-response", "bug", "Bug", " BUG", "BUG ", "1"})
    void rejectsInvalidCategory(String value) {
        assertInvalid(response(FINDING.replace("BUG", value)), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "2", "\"1\"", "\"null\"", "1.0", "1e0", "true", "[]", "{}",
            "2147483648", "4294967297", "9999999999999999999999999"})
    void rejectsInvalidLineWithoutReturningPartialResults(String value) {
        assertInvalid(response(FINDING, atLine(value)), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"x", "x\n", "x\r\n", "x\r", "\nx\n", "x\n\n", "a\n\nb", "a\r\nb\r\n",
            "a\rb\rc", "a\r\nb\rc\n", "\r\nx\n\r\tb\r\n", "a\u2028b\u2029c\u0085d"})
    void matchesPromptLineBoundaries(String code) {
        String prompt = new ReviewPromptBuilder(mapper).build(new ReviewRequest("Java", code));
        int last = mapper.readTree(prompt.substring(prompt.lastIndexOf('\n') + 1)).get("lines").size();

        assertLineBounds(code, last);
    }

    @Test
    void handlesMaximumLengthSource() {
        assertLineBounds("x".repeat(10_000), 1);
        assertLineBounds("x\n".repeat(5_000), 5_000);
    }

    private void assertLineBounds(String code, int last) {
        var result = parser.parse(response(FINDING, atLine(String.valueOf(last))), code);
        assertThat(result.findings()).extracting(ReviewFinding::lineNumber).containsExactly(1, last);
        assertInvalid(response(atLine(String.valueOf(last + 1))), code);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \n\t"})
    void rejectsAbsentSourceAsCallerError(String source) {
        var error = assertThrows(IllegalArgumentException.class, () -> parser.parse(EMPTY, source));
        assertThat(error).hasMessage("Source code is required").hasNoCause();
    }

    @Test
    void limitsRawLengthBeforeParsing() {
        String limit = EMPTY + " ".repeat(65_536 - EMPTY.length());
        assertThat(parser.parse(limit, SOURCE).findings()).isEmpty();
        assertInvalid(limit + " ", SOURCE);
    }

    @Test
    void keepsStrictReaderSettingsLocal() {
        var shared = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();
        var strict = new ReviewResponseParser(shared);
        String duplicate = EMPTY.replace("{", "{\"summary\":\"Other\",");
        for (String json : List.of(duplicate, EMPTY + EMPTY)) {
            assertThrows(InvalidReviewResponseException.class, () -> strict.parse(json, SOURCE));
            assertThat(shared.readTree(json)).isEqualTo(mapper.readTree(EMPTY));
        }
    }

    @Test
    void hidesSensitiveValuesInSyntaxAndPropertyErrors() {
        assertInvalid("{\"private-response\":private-source}", SOURCE);
        assertInvalid(EMPTY.replace("{", "{\"private-response\":\"private-source\","), SOURCE);
        assertInvalid(response(FINDING.replace("HIGH", "private-source private-response")), SOURCE);
    }

    private void assertInvalid(String json, String source) {
        var error = assertThrows(InvalidReviewResponseException.class, () -> parser.parse(json, source));
        assertThat(error).hasMessage("Invalid AI review response").hasNoCause();
        assertThat(error.getSuppressed()).isEmpty();
        assertThat(error.toString()).doesNotContain("private-response", "private-source");
    }

    private String atLine(String value) {
        return FINDING.replace("\"lineNumber\":1", "\"lineNumber\":" + value);
    }

    private String response(String... findings) {
        return "{\"summary\":\"OK\",\"findings\":[" + String.join(",", findings) + "]}";
    }
}
