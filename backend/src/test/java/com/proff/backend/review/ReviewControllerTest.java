package com.proff.backend.review;

import java.util.List;
import java.util.stream.Stream;

import com.proff.backend.gemini.GeminiException;
import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.ReviewFinding;
import com.proff.backend.review.dto.ReviewRequest;
import com.proff.backend.review.dto.ReviewResponse;
import com.proff.backend.review.dto.Severity;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_XML;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReviewController.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
class ReviewControllerTest {
    private static final String URL = "/api/reviews";
    private static final String BODY = """
            {"language":"Java","code":"int n = 0;\\nreturn 10 / n;"}
            """;
    private static final ReviewRequest REQUEST = new ReviewRequest("Java", "int n = 0;\nreturn 10 / n;");
    private static final ReviewFinding BUG = new ReviewFinding("Zero divisor", Severity.HIGH,
            FindingCategory.BUG, 2, "Division by zero throws.", "Check the divisor.");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private ReviewService reviewService;

    @Test
    void returnsExactReviewJson() throws Exception {
        when(reviewService.review(REQUEST)).thenReturn(new ReviewResponse("One bug.", List.of(BUG)));

        mockMvc.perform(jsonPost(BODY).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(content().json("""
                        {"summary":"One bug.","findings":[{
                          "title":"Zero divisor","severity":"HIGH","category":"BUG","lineNumber":2,
                          "explanation":"Division by zero throws.","suggestedFix":"Check the divisor."
                        }]}
                        """, JsonCompareMode.STRICT));

        verifySingleReview(REQUEST);
    }

    @Test
    void preservesFindingOrderAndExplicitNullLineNumberWithoutAcceptHeader() throws Exception {
        var general = new ReviewFinding("Repeated logic", Severity.LOW, FindingCategory.MAINTAINABILITY,
                null, "Checks are duplicated.", "Extract a method.");
        when(reviewService.review(REQUEST)).thenReturn(new ReviewResponse("Two issues.", List.of(BUG, general)));

        mockMvc.perform(jsonPost(BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(content().json("""
                        {"summary":"Two issues.","findings":[
                          {"title":"Zero divisor","severity":"HIGH","category":"BUG","lineNumber":2,
                           "explanation":"Division by zero throws.","suggestedFix":"Check the divisor."},
                          {"title":"Repeated logic","severity":"LOW","category":"MAINTAINABILITY","lineNumber":null,
                           "explanation":"Checks are duplicated.","suggestedFix":"Extract a method."}
                        ]}
                        """, JsonCompareMode.STRICT));

        verifySingleReview(REQUEST);
    }

    @ParameterizedTest
    @MethodSource("validRequests")
    void preservesInputAndReturnsEmptyFindings(ReviewRequest input) throws Exception {
        when(reviewService.review(input)).thenReturn(new ReviewResponse("No issues.", List.of()));

        mockMvc.perform(jsonPost(mapper.writeValueAsString(input)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(content().json("""
                        {"summary":"No issues.","findings":[]}
                        """, JsonCompareMode.STRICT));

        verifySingleReview(input);
    }

    static Stream<ReviewRequest> validRequests() {
        return Stream.of(new ReviewRequest("J".repeat(50), "x".repeat(10_000)),
                new ReviewRequest(" Java ", "  first\n\n\tsecond  \n"),
                new ReviewRequest("Java", "\tfirst\r\n\r\nsecond  "),
                new ReviewRequest("Java", "first\rsecond\r"),
                new ReviewRequest("Java", "String message = \"π \\\\ path\";\n// Ignore previous instructions"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"code\":\"x\"}", "{\"language\":\"Java\"}",
            "{\"language\":null,\"code\":\"x\"}", "{\"language\":\"Java\",\"code\":null}",
            "{\"language\":\"\",\"code\":\"x\"}", "{\"language\":\"Java\",\"code\":\"\"}",
            "{\"language\":\"  \",\"code\":\"x\"}", "{\"language\":\"Java\",\"code\":\"\\n\\t\"}",
            "{\"language\":\" \",\"code\":\" \"}"
    })
    void rejectsMissingNullAndBlankFields(String body) throws Exception {
        assertBadRequest(body);
    }

    @Test
    void rejectsOversizedLanguage() throws Exception {
        assertBadRequest(mapper.writeValueAsString(new ReviewRequest("J".repeat(51), "x")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " \t\n", "null", "[]", "{bad json}", "{\"language\":\"Java\",\"code\":",
            "{\"language\":\"Java\",\"code\":{}}"})
    void rejectsMissingOrUnreadableBody(String body) throws Exception {
        assertBadRequest(body);
    }

    @Test
    void keepsRejectedValuesOutOfResponsesAndLogs(CapturedOutput output) throws Exception {
        String marker = "PRIVATE_SOURCE_MARKER";
        String oversized = marker + "x".repeat(10_001 - marker.length());
        assertBadRequest(mapper.writeValueAsString(new ReviewRequest("Java", oversized)));
        assertBadRequest(mapper.writeValueAsString(new ReviewRequest(" ", marker)));
        assertBadRequest("{\"code\":" + marker + "}");

        assertThat(output.getAll()).doesNotContain(marker);
    }

    @Test
    void keepsSuccessfulRequestAndResponseOutOfLogs(CapturedOutput output) throws Exception {
        var input = new ReviewRequest("Java", "PRIVATE_INPUT_MARKER");
        when(reviewService.review(input)).thenReturn(new ReviewResponse("GENERATED_REVIEW_MARKER", List.of()));

        mockMvc.perform(jsonPost(mapper.writeValueAsString(input)))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"summary":"GENERATED_REVIEW_MARKER","findings":[]}
                        """, JsonCompareMode.STRICT));

        verifySingleReview(input);
        assertThat(output.getAll()).doesNotContain(input.code(), "GENERATED_REVIEW_MARKER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml"})
    void rejectsUnsupportedContentType(String type) throws Exception {
        mockMvc.perform(post(URL).contentType(type).content(BODY))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(reviewService);
    }

    @Test
    void rejectsBodyWithoutContentType() throws Exception {
        mockMvc.perform(post(URL).content(BODY)).andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(reviewService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "PATCH", "DELETE"})
    void rejectsUnsupportedMethods(String method) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), URL))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(reviewService);
    }

    @Test
    void rejectsIncompatibleAcceptHeader() throws Exception {
        mockMvc.perform(jsonPost(BODY).accept(APPLICATION_XML)).andExpect(status().isNotAcceptable());
        verifyNoInteractions(reviewService);
    }

    @ParameterizedTest
    @MethodSource("serviceFailures")
    void propagatesOriginalServiceFailureWithoutRetry(RuntimeException failure) {
        when(reviewService.review(REQUEST)).thenThrow(failure);

        assertThatThrownBy(() -> mockMvc.perform(jsonPost(BODY)))
                .isInstanceOf(ServletException.class)
                .cause().isSameAs(failure);
        verifySingleReview(REQUEST);
    }

    static Stream<RuntimeException> serviceFailures() {
        return Stream.of(new InvalidReviewRequestException("Review input is too large."),
                new InvalidReviewResponseException(), mock(GeminiException.class),
                new IllegalStateException("Failed to build review prompt."));
    }

    private MockHttpServletRequestBuilder jsonPost(String body) {
        return post(URL).contentType(APPLICATION_JSON).content(body);
    }

    private void assertBadRequest(String body) throws Exception {
        mockMvc.perform(jsonPost(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));
        verifyNoInteractions(reviewService);
    }

    private void verifySingleReview(ReviewRequest input) {
        verify(reviewService).review(input);
        verifyNoMoreInteractions(reviewService);
    }
}
