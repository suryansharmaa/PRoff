package com.proff.backend.review;

import java.util.stream.Stream;

import com.proff.backend.gemini.GeminiException;
import com.proff.backend.gemini.GeminiService;
import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.ReviewFinding;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.Severity;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ReviewServiceTest {
    private static final ReviewRequest REQUEST = new ReviewRequest("Java", "int n = 0;\r\nreturn 1 / n;\r\n");
    private static final String NO_FINDINGS = """
            {"summary":"No issues found.","findings":[]}
            """;
    private static final String REVIEW = """
            {"summary":"One bug.","findings":[{
              "title":"Division by zero","severity":"HIGH","category":"BUG","lineNumber":2,
              "explanation":"The divisor is zero.","suggestedFix":"Check the divisor first."
            }]}
            """;

    private static ValidatorFactory validatorFactory;

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void tearDown() {
        validatorFactory.close();
    }

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ReviewPromptBuilder promptBuilder = new ReviewPromptBuilder(mapper);
    private final ReviewResponseSchema schema = new ReviewResponseSchema(mapper);
    private final GeminiService gemini = mock(GeminiService.class);
    private final ReviewService service = new ReviewService(validatorFactory.getValidator(),
            promptBuilder, schema, gemini, new ReviewResponseParser(mapper));

    @Test
    void sendsNumberedPromptAndSchemaOnceAndReturnsValidatedFindings() {
        String prompt = promptBuilder.build(REQUEST);
        when(gemini.generateJson(prompt, schema.build())).thenReturn(REVIEW);

        var response = service.review(REQUEST);

        assertThat(response.summary()).isEqualTo("One bug.");
        assertThat(response.findings()).containsExactly(new ReviewFinding("Division by zero",
                Severity.HIGH, FindingCategory.BUG, 2, "The divisor is zero.", "Check the divisor first."));
        verify(gemini).generateJson(prompt, schema.build());
        verifyNoMoreInteractions(gemini);
    }

    @ParameterizedTest
    @MethodSource("acceptedRequests")
    void acceptsInBudgetRequestsAndReturnsEmptyFindings(ReviewRequest request) {
        when(gemini.generateJson(any(), any())).thenReturn(NO_FINDINGS);

        var response = service.review(request);

        assertThat(response.summary()).isEqualTo("No issues found.");
        assertThat(response.findings()).isEmpty();
        verify(gemini).generateJson(promptBuilder.build(request), schema.build());
        verifyNoMoreInteractions(gemini);
    }

    static Stream<ReviewRequest> acceptedRequests() {
        return Stream.of(new ReviewRequest("J".repeat(50), "x".repeat(10_000)),
                new ReviewRequest("Java", "x\n".repeat(501)),
                requestWithPromptLength(24_999), requestWithPromptLength(25_000));
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("invalidRequests")
    void rejectsInvalidInputBeforeBuildingPrompt(ReviewRequest request) {
        var builder = mock(ReviewPromptBuilder.class);
        var reviewService = new ReviewService(validatorFactory.getValidator(), builder,
                schema, gemini, new ReviewResponseParser(mapper));

        assertThatThrownBy(() -> reviewService.review(request))
                .isInstanceOf(InvalidReviewRequestException.class)
                .hasMessage("Invalid review request.")
                .hasNoCause();
        verifyNoInteractions(builder, gemini);
    }

    static Stream<ReviewRequest> invalidRequests() {
        return Stream.of(new ReviewRequest(null, "private source"),
                new ReviewRequest(" ", "private source"),
                new ReviewRequest("J".repeat(51), "private source"),
                new ReviewRequest("Java", null),
                new ReviewRequest("Java", "\n\t"),
                new ReviewRequest("Java", "x".repeat(10_001)));
    }

    @ParameterizedTest
    @MethodSource("oversizedPrompts")
    void rejectsExpandedPromptsBeforeCallingGemini(ReviewRequest request) {
        assertThatThrownBy(() -> service.review(request))
                .isInstanceOf(InvalidReviewRequestException.class)
                .hasMessage("Review input is too large. Submit a smaller code snippet.")
                .hasNoCause();
        verifyNoInteractions(gemini);
    }

    static Stream<ReviewRequest> oversizedPrompts() {
        return Stream.of(requestWithPromptLength(25_001),
                new ReviewRequest("Java", "x" + "\n".repeat(9_999)),
                new ReviewRequest("Java", "x" + "\0".repeat(9_999)));
    }

    private static ReviewRequest requestWithPromptLength(int length) {
        var builder = new ReviewPromptBuilder(JsonMapper.builder().build());
        String code = "x" + "\0".repeat(3_500);
        int padding = length - builder.build(new ReviewRequest("Java", code)).length();
        var request = new ReviewRequest("Java", code + "x".repeat(padding));
        assertThat(builder.build(request)).hasSize(length);
        return request;
    }

    @Test
    void discardsJacksonDiagnosticsWhenPromptSerializationFails() {
        var builder = mock(ReviewPromptBuilder.class);
        var failure = mock(JacksonException.class);
        when(failure.getMessage()).thenReturn("private source");
        when(builder.build(REQUEST)).thenThrow(failure);
        var reviewService = new ReviewService(validatorFactory.getValidator(), builder,
                schema, gemini, new ReviewResponseParser(mapper));

        assertThatThrownBy(() -> reviewService.review(REQUEST))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Failed to build review prompt.")
                .hasNoCause();
        verifyNoInteractions(gemini);
    }

    @Test
    void propagatesOriginalGeminiFailureWithoutRetryOrFallback() {
        var failure = mock(GeminiException.class);
        when(gemini.generateJson(any(), any())).thenThrow(failure);

        assertThatThrownBy(() -> service.review(REQUEST)).isSameAs(failure);
        verify(gemini).generateJson(any(), any());
        verifyNoMoreInteractions(gemini);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"private malformed output", " "})
    void rejectsInvalidOutputWithoutRetry(String output) {
        when(gemini.generateJson(any(), any())).thenReturn(output);

        assertThatThrownBy(() -> service.review(REQUEST))
                .isInstanceOf(InvalidReviewResponseException.class)
                .hasMessage("Invalid AI review response")
                .hasNoCause();
        verify(gemini).generateJson(any(), any());
        verifyNoMoreInteractions(gemini);
    }

    @Test
    void rejectsLineBeyondOriginalSourceEvenWhenPromptHasMoreLines() {
        when(gemini.generateJson(any(), any())).thenReturn(REVIEW);
        var oneLine = new ReviewRequest("Java", "return 1 / 0;\n");

        assertThatThrownBy(() -> service.review(oneLine))
                .isInstanceOf(InvalidReviewResponseException.class);
        verify(gemini).generateJson(any(), any());
        verifyNoMoreInteractions(gemini);
    }
}
