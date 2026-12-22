package com.proff.backend.review.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewRequestValidationTest {
    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        validatorFactory.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Java", "C++", "C#", "F#", "Visual Basic .NET", "unknownLanguage"})
    void acceptsFlexibleLanguageNames(String language) {
        var request = new ReviewRequest(language, "int x = 1;");

        assertThat(validator.validate(request)).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n", "\r\n", " \t\n ", "\u2003"})
    void rejectsBlankLanguage(String language) {
        var request = new ReviewRequest(language, "int x = 1;");

        assertViolation(request, "language", "Language is required.");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n", "\r\n", " \t\n ", "\u2003"})
    void rejectsBlankCode(String code) {
        var request = new ReviewRequest("Java", code);

        assertViolation(request, "code", "Code is required.");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 49, 50})
    void acceptsLanguageWithinLimits(int length) {
        var request = new ReviewRequest("C".repeat(length), "x");

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsOversizedLanguage() {
        var request = new ReviewRequest("a".repeat(51), "x");

        assertViolation(request, "language", "Language must not exceed 50 characters.");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 9_999, 10_000})
    void acceptsCodeWithinLimits(int length) {
        var request = new ReviewRequest("Python", "x".repeat(length));

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsOversizedCodeWithoutExposingSourceInMessage() {
        String marker = "privateSource";
        String code = marker + "x".repeat(10_001 - marker.length());

        assertViolation(new ReviewRequest("Java", code), "code", "Code must not exceed 10000 characters.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void preservesOriginalCodeFormatting(String newline) {
        String code = String.join(newline, "", "def greet(name):", "\tif name:", "\t    print(name)  ", "", "");
        var request = new ReviewRequest("Python", code);

        assertThat(validator.validate(request)).isEmpty();
        assertThat(request.code()).isEqualTo(code);
    }

    @Test
    void reportsBothInvalidFields() {
        var violations = validator.validate(new ReviewRequest(null, " "));

        assertThat(violations).extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("language", "code");
    }

    @Test
    void reportsBothConstraintsForOversizedBlankCode() {
        var violations = validator.validate(new ReviewRequest("Java", " ".repeat(10_001)));

        assertThat(violations).extracting(violation -> violation.getMessage())
                .containsExactlyInAnyOrder("Code is required.", "Code must not exceed 10000 characters.");
    }

    private void assertViolation(ReviewRequest request, String field, String message) {
        assertThat(validator.validate(request)).singleElement().satisfies(violation -> {
            assertThat(violation.getPropertyPath().toString()).isEqualTo(field);
            assertThat(violation.getMessage()).isEqualTo(message);
        });
    }
}
