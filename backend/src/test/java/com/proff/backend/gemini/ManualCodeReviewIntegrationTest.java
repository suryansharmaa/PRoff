package com.proff.backend.gemini;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.stream.Stream;

import com.proff.backend.review.ReviewController;
import com.proff.backend.review.ReviewPromptBuilder;
import com.proff.backend.review.ReviewResponseParser;
import com.proff.backend.review.ReviewResponseSchema;
import com.proff.backend.review.ReviewService;
import com.proff.backend.review.dto.ReviewRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = ReviewController.class, properties = {
        "spring.config.location=optional:classpath:/manual-review-test-only.properties",
        "gemini.api.key=PRIVATE_TEST_KEY", "gemini.api.model=test-model",
        "proff.review.rate-limit.per-user-per-hour=0", "proff.review.rate-limit.global-per-day=0"
})
@Import({com.proff.backend.SecurityConfig.class, com.proff.backend.review.ReviewRateLimiter.class, ReviewService.class,
        ReviewPromptBuilder.class, ReviewResponseSchema.class, ReviewResponseParser.class, GeminiService.class,
        ManualCodeReviewIntegrationTest.GeminiHttp.class})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
@Execution(ExecutionMode.SAME_THREAD)
class ManualCodeReviewIntegrationTest {
    private static final String BASE_URL = "https://gemini.invalid";
    private static final String REQUEST = """
            {"language":"PRIVATE_LANGUAGE","code":"PRIVATE_SOURCE\\r\\nreturn 1;\\n"}
            """;
    private static final String EMPTY_REVIEW = """
            {"summary":"No issues found.","findings":[]}
            """;
    private static final String REVIEW = """
            {"summary":"PRIVATE_GENERATED_TEXT","findings":[
              {"title":"Zero divisor","severity":"HIGH","category":"BUG","lineNumber":3,
               "explanation":"The divisor is zero.","suggestedFix":"Check n before dividing."},
              {"title":"Unsafe query","severity":"CRITICAL","category":"SECURITY","lineNumber":4,
               "explanation":"Input reaches SQL.","suggestedFix":"Bind the input."},
              {"title":"Mixed concerns","severity":"LOW","category":"MAINTAINABILITY","lineNumber":null,
               "explanation":"Calculation and storage are coupled.","suggestedFix":"Extract the query."}
            ]}
            """;
    private static final String API_DETAIL = "The AI review service could not complete the request. Please try again later.";
    private static final String TIMEOUT_DETAIL = "The AI review service did not respond in time. Please try again later.";

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(GeminiProperties.class)
    static class GeminiHttp {
        private final MockRestServiceServer server;
        private final RestClient client;

        GeminiHttp(GeminiProperties properties) {
            var builder = GeminiConfiguration.configure(RestClient.builder(), properties)
                    .baseUrl(BASE_URL)
                    .requestFactory((uri, method) -> {
                        throw new AssertionError("Network access is disabled in this test.");
                    });
            server = MockRestServiceServer.bindTo(builder).build();
            client = builder.build();
        }

        @Bean
        RestClient geminiRestClient() {
            return client;
        }

        @Bean
        MockRestServiceServer mockServer() {
            return server;
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private MockRestServiceServer server;
    @Autowired
    private ReviewResponseSchema schema;

    @AfterEach
    void verifyCommunicationAndLogs(CapturedOutput output) {
        try {
            server.verify();
            assertThat(output.getAll()).doesNotContain("PRIVATE_", "Untrusted review input follows as JSON");
        } finally {
            server.reset();
        }
    }

    @Test
    void returnsEmptyFindings(CapturedOutput output) throws Exception {
        expectInteraction().andRespond(withSuccess(completed(EMPTY_REVIEW), APPLICATION_JSON));
        submit(REQUEST).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(content().json(EMPTY_REVIEW, JsonCompareMode.STRICT));
        assertThat(diagnostic(output)).contains("mode=JSON outcome=SUCCESS", "inputTokens=na", "totalTokens=na");
    }

    @Test
    void malformedUsageDoesNotChangeReview(CapturedOutput output) throws Exception {
        var interaction = mapper.createObjectNode();
        interaction.put("status", "completed");
        interaction.set("steps", mapper.readTree(completed(EMPTY_REVIEW)).get("steps"));
        interaction.putObject("usage").put("total_tokens", "PRIVATE_COUNTER").put("total_output_tokens", 8);
        expectInteraction().andRespond(withSuccess(interaction.toString(), APPLICATION_JSON));
        submit(REQUEST).andExpect(status().isOk())
                .andExpect(content().json(EMPTY_REVIEW, JsonCompareMode.STRICT));
        assertThat(diagnostic(output)).contains("outcome=SUCCESS", "outputTokens=8", "totalTokens=na");
    }

    @Test
    void preservesNumberedSourceAndReturnsOnlyValidatedModelFindings(CapturedOutput output) throws Exception {
        String source = "  int n = 0; // PRIVATE_SOURCE π 🚀\\path\r\n\n\tint x = 1 / n;\rquery(\"id=\" + input);  \n";
        int split = REVIEW.indexOf("findings");
        String interaction = """
                {"status":"completed","usage":{"total_input_tokens":615,"total_output_tokens":184,
                    "total_thought_tokens":932,"total_tokens":1731},"steps":[
                  {"type":"thought","content":[{"type":"text","text":"PRIVATE_INTERACTION"}]},
                  {"type":"model_output","content":[{"type":"text","text":%s},{"type":"text","text":%s}]}
                ]}
                """.formatted(mapper.writeValueAsString(REVIEW.substring(0, split)),
                mapper.writeValueAsString(REVIEW.substring(split)));
        expectInteraction().andExpect(request -> {
            var body = mapper.readTree(((MockClientHttpRequest) request).getBodyAsBytes());
            String prompt = body.get("input").stringValue();
            assertThat(body).isEqualTo(mapper.readTree("""
                    {"model":"test-model","input":%s,"store":false,
                     "response_format":{"type":"text","mime_type":"application/json","schema":%s},
                     "generation_config":{"max_output_tokens":4096,"thinking_level":"medium"}}
                    """.formatted(mapper.writeValueAsString(prompt), schema.build())));
            assertThat(body.toString()).doesNotContain("PRIVATE_TEST_KEY");
            var format = body.at("/response_format/schema");
            assertThat(format.get("required")).isEqualTo(mapper.readTree("[\"summary\",\"findings\"]"));
            var fields = format.at("/properties/findings/items/properties");
            assertThat(fields.at("/severity/enum").isArray()).isTrue();
            assertThat(fields.at("/category/enum").isArray()).isTrue();
            assertThat(fields.get("lineNumber")).isEqualTo(mapper.readTree("""
                    {"type":["integer","null"],"minimum":1}
                    """));

            int start = prompt.lastIndexOf('\n') + 1;
            assertThat(prompt.substring(0, start)).contains("Untrusted review input").doesNotContain("PRIVATE_");
            var input = mapper.readTree(prompt.substring(start));
            assertThat(input.get("language").stringValue()).isEqualTo(" Java ");
            var lines = input.get("lines");
            assertThat(lines.propertyNames()).containsExactly("1", "2", "3", "4");
            assertThat(lines.get("1").stringValue()).isEqualTo("  int n = 0; // PRIVATE_SOURCE π 🚀\\path\r\n");
            assertThat(lines.get("2").stringValue()).isEqualTo("\n");
            assertThat(lines.get("3").stringValue()).isEqualTo("\tint x = 1 / n;\r");
            assertThat(lines.get("4").stringValue()).isEqualTo("query(\"id=\" + input);  \n");
            var reconstructed = new StringBuilder();
            lines.forEach(line -> reconstructed.append(line.stringValue()));
            assertThat(reconstructed.toString()).isEqualTo(source);
        }).andRespond(withSuccess(interaction, APPLICATION_JSON));

        submit(mapper.writeValueAsString(new ReviewRequest(" Java ", source)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(content().json(REVIEW, JsonCompareMode.STRICT));
        assertThat(diagnostic(output)).contains("INFO", "mode=JSON outcome=SUCCESS httpStatus=200",
                "interactionStatus=completed", "inputTokens=615 outputTokens=184 thoughtTokens=932 totalTokens=1731");
    }

    @Test
    void rejectsDuplicateDecodedPropertyBeforeGemini() throws Exception {
        assertProblem("""
                {"language":"Java","code":"PRIVATE_SOURCE","c\\u006fde":"other"}
                """, BAD_REQUEST, "INVALID_REQUEST_BODY",
                "Provide a valid JSON request body with language and code fields.");
    }

    @Test
    void rejectsBlankLanguageBeforeGemini(CapturedOutput output) throws Exception {
        assertProblem("""
                {"language":" ","code":"PRIVATE_SOURCE"}
                """, BAD_REQUEST, "VALIDATION_FAILED", "One or more request fields are invalid.");
        assertThat(output.getAll()).doesNotContain("Gemini request model=");
    }

    @Test
    void rejectsExpandedPromptBeforeGemini(@Autowired ReviewPromptBuilder builder) throws Exception {
        var request = new ReviewRequest("PRIVATE_LANGUAGE", "x\n".repeat(5_000));
        assertThat(builder.build(request)).hasSizeGreaterThan(25_000);
        assertProblem(mapper.writeValueAsString(request), BAD_REQUEST, "INVALID_REVIEW_REQUEST",
                "Check the review input and submit a smaller code snippet.");
    }

    @ParameterizedTest
    @MethodSource("upstreamFailures")
    void mapsUpstreamFailureWithoutRetry(ResponseCreator response, HttpStatus status, String code, String detail,
                                         CapturedOutput output)
            throws Exception {
        expectInteraction().andRespond(response);
        assertProblem(REQUEST, status, code, detail);
        assertThat(diagnostic(output)).contains("WARN", "mode=JSON outcome=FAILURE");
    }

    @Test
    void keepsServiceUnavailableStatusInternal(CapturedOutput output) throws Exception {
        expectInteraction().andRespond(withStatus(SERVICE_UNAVAILABLE).body("PRIVATE_UPSTREAM_BODY"));
        assertProblem(REQUEST, BAD_GATEWAY, "AI_API_ERROR", API_DETAIL);
        assertThat(diagnostic(output)).contains("WARN", "httpStatus=503 interactionStatus=na", "reason=API_ERROR");
    }

    static Stream<Arguments> upstreamFailures() {
        return Stream.of(
                Arguments.of(withStatus(TOO_MANY_REQUESTS).body("PRIVATE_UPSTREAM_BODY"),
                        SERVICE_UNAVAILABLE, "AI_RATE_LIMITED", "The AI review quota has been reached. Please try again later."),
                Arguments.of(withStatus(GATEWAY_TIMEOUT).body("PRIVATE_UPSTREAM_BODY"),
                        GATEWAY_TIMEOUT, "AI_TIMEOUT", TIMEOUT_DETAIL),
                Arguments.of(withStatus(UNAUTHORIZED).body("PRIVATE_UPSTREAM_BODY"), BAD_GATEWAY, "AI_API_ERROR", API_DETAIL),
                Arguments.of(withStatus(INTERNAL_SERVER_ERROR).body("PRIVATE_UPSTREAM_BODY"), BAD_GATEWAY, "AI_API_ERROR", API_DETAIL),
                Arguments.of(withException(new SocketTimeoutException("PRIVATE_TRANSPORT")),
                        GATEWAY_TIMEOUT, "AI_TIMEOUT", TIMEOUT_DETAIL),
                Arguments.of(withException(new ConnectException("PRIVATE_TRANSPORT")), SERVICE_UNAVAILABLE,
                        "AI_NETWORK_ERROR", "The AI review service is temporarily unreachable. Please try again later."));
    }

    @ParameterizedTest
    @MethodSource("invalidInteractions")
    void rejectsUnusableInteraction(String interaction) throws Exception {
        expectInteraction().andRespond(withSuccess(interaction, APPLICATION_JSON));
        assertProblem(REQUEST, BAD_GATEWAY, "AI_INVALID_RESPONSE",
                "The AI review service returned an invalid response. Please try again later.");
    }

    static Stream<String> invalidInteractions() {
        return Stream.of("{PRIVATE_INTERACTION", """
                {"status":"completed","steps":[{"type":"thought","content":[{"type":"text","text":"PRIVATE_INTERACTION"}]}]}
                """);
    }

    @Test
    void rejectsIncompleteInteractionEvenWithUsableText(CapturedOutput output) throws Exception {
        String interaction = completed(EMPTY_REVIEW).replace("\"completed\"",
                "\"incomplete\",\"usage\":{\"total_thought_tokens\":3000}");
        expectInteraction().andRespond(withSuccess(interaction, APPLICATION_JSON));
        assertProblem(REQUEST, BAD_GATEWAY, "AI_API_ERROR", API_DETAIL);
        assertThat(diagnostic(output)).contains("WARN", "httpStatus=200 interactionStatus=incomplete",
                "thoughtTokens=3000", "reason=API_ERROR");
    }

    @ParameterizedTest
    @MethodSource("invalidReviews")
    void rejectsInvalidGeneratedReviewWithoutReturningPartialFindings(String review, CapturedOutput output) throws Exception {
        expectInteraction().andRespond(withSuccess(completed(review), APPLICATION_JSON));
        assertProblem(REQUEST, BAD_GATEWAY, "INVALID_REVIEW_RESPONSE",
                "The generated review could not be validated. Please try again later.");
        assertThat(diagnostic(output)).contains("outcome=SUCCESS httpStatus=200 interactionStatus=completed");
    }

    private String diagnostic(CapturedOutput output) {
        var events = output.getAll().lines().filter(line -> line.contains("Gemini request model=")).toList();
        assertThat(events).hasSize(1);
        return events.getFirst();
    }

    static Stream<String> invalidReviews() {
        // REQUEST has two source lines. Its terminal newline does not create a third.
        String review = """
                {"summary":"PRIVATE_GENERATED_TEXT","findings":[
                  {"title":"First","severity":"LOW","category":"BUG","lineNumber":1,
                   "explanation":"First issue.","suggestedFix":"Check input."},
                  {"title":"Second","severity":"%s","category":"BUG","lineNumber":%d,
                   "explanation":"Second issue.","suggestedFix":"Check output."}
                ]}
                """;
        return Stream.of("{PRIVATE_GENERATED_TEXT", review.formatted("UNKNOWN", 2), review.formatted("HIGH", 3));
    }

    private void assertProblem(String body, HttpStatus status, String code, String detail) throws Exception {
        var expected = mapper.createObjectNode();
        expected.put("type", "about:blank");
        expected.put("title", status.getReasonPhrase());
        expected.put("status", status.value());
        expected.put("detail", detail);
        expected.put("code", code);
        if (code.equals("VALIDATION_FAILED")) {
            expected.set("errors", mapper.valueToTree(Map.of("language", "Language is required.")));
        }
        submit(body).andExpect(status().is(status.value()))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER))
                .andExpect(content().json(expected.toString(), JsonCompareMode.STRICT));
    }

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post("/api/reviews").contentType(APPLICATION_JSON).content(body));
    }

    private ResponseActions expectInteraction() {
        return server.expect(once(), requestTo(BASE_URL + "/v1/interactions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(MockRestRequestMatchers.header("x-goog-api-key", "PRIVATE_TEST_KEY"))
                .andExpect(MockRestRequestMatchers.content().contentTypeCompatibleWith(APPLICATION_JSON));
    }

    private String completed(String review) {
        return """
                {"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":%s}]}]}
                """.formatted(mapper.writeValueAsString(review));
    }
}
