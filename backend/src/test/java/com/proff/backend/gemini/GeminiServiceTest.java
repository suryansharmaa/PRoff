package com.proff.backend.gemini;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

import com.proff.backend.review.ReviewResponseSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static com.proff.backend.gemini.GeminiException.Reason.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(OutputCaptureExtension.class)
class GeminiServiceTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ReviewResponseSchema reviewSchema = new ReviewResponseSchema(mapper);
    private MockRestServiceServer server;
    private GeminiService service;

    @BeforeEach
    void setUp() {
        configureService("test-model");
    }

    private void configureService(String model) {
        var properties = new GeminiProperties("test-only", model);
        var builder = GeminiConfiguration.configure(RestClient.builder(), properties);
        server = MockRestServiceServer.bindTo(builder).build();
        service = new GeminiService(builder.build(), properties);
    }

    @Test
    void sendsStatelessRequestAndReturnsOnlyModelText(CapturedOutput output) {
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1/interactions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-only"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"model":"test-model","input":"Explain this","store":false}
                        """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"id":"example","status":"completed","steps":[
                          {"type":"thought","content":[{"type":"text","text":"hidden"}]},
                          {"type":"model_output","content":[
                            {"type":"text","text":"Hello "},
                            {"type":"image","data":"ignored"},
                            {"type":"text","text":"world"}
                          ]}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(service.generateText("Explain this")).isEqualTo("Hello world");
        server.verify();
        assertThat(event(output)).contains("INFO", "model=unknown mode=TEXT outcome=SUCCESS httpStatus=200",
                "interactionStatus=completed", "inputTokens=na outputTokens=na thoughtTokens=na totalTokens=na reason=na");
        assertThat(output.getAll()).doesNotContain("Explain this", "hidden", "Hello world", "test-only");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void rejectsBlankPromptsLocally(String prompt, CapturedOutput output) {
        assertThrows(IllegalArgumentException.class, () -> service.generateText(prompt));
        assertThrows(IllegalArgumentException.class, () -> service.generateJson(prompt, reviewSchema.build()));
        assertThat(output.getAll()).doesNotContain("Gemini request model=");
        server.verify();
    }

    @Test
    void sendsStructuredRequestAndReturnsOnlyModelTextInOrder() {
        var schema = mapper.readTree("""
                {"type":"object","properties":{"summary":{"type":"string"}},
                 "required":["summary"],"additionalProperties":false}
                """);
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1/interactions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-only"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "model":"test-model","input":"Review this code","store":false,
                          "response_format":{
                            "type":"text","mime_type":"application/json",
                            "schema":{"type":"object","properties":{"summary":{"type":"string"}},
                                      "required":["summary"],"additionalProperties":false}
                          },
                          "generation_config":{"max_output_tokens":4096,"thinking_level":"medium"}
                        }
                        """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"status":"completed","steps":[
                          {"type":"thought","content":[{"type":"text","text":"hidden"}]},
                          {"type":"model_output","content":[
                            {"type":"text","text":"{\\"summary\\": "},
                            {"type":"text","text":"\\"OK\\"}"}
                          ]}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(service.generateJson("Review this code", schema)).isEqualTo("{\"summary\": \"OK\"}");
        server.verify();
    }

    @Test
    void appliesMediumThinkingOnlyToStructuredGeneration(CapturedOutput output) {
        var schema = mapper.readTree("""
                {"type":"object"}
                """);
        server.expect(content().json("""
                {"model":"test-model","input":"PRIVATE_JSON_PROMPT","store":false,
                 "response_format":{"type":"text","mime_type":"application/json","schema":{"type":"object"}},
                 "generation_config":{"max_output_tokens":4096,"thinking_level":"medium"}}
                """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"status":"completed","steps":[{"type":"model_output",
                         "content":[{"type":"text","text":"{\\"summary\\":\\"PRIVATE_JSON_RESULT\\"}"}]}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(content().json("""
                {"model":"test-model","input":"PRIVATE_TEXT_PROMPT","store":false}
                """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"status":"completed","steps":[{"type":"model_output",
                         "content":[{"type":"text","text":"PRIVATE_TEXT_RESULT"}]}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(service.generateJson("PRIVATE_JSON_PROMPT", schema)).isEqualTo("{\"summary\":\"PRIVATE_JSON_RESULT\"}");
        assertThat(service.generateText("PRIVATE_TEXT_PROMPT")).isEqualTo("PRIVATE_TEXT_RESULT");
        server.verify();

        var events = output.getAll().lines().filter(line -> line.contains("Gemini request model=")).toList();
        assertThat(events).hasSize(2);
        assertThat(events.getFirst()).contains("mode=JSON outcome=SUCCESS");
        assertThat(events.getLast()).contains("mode=TEXT outcome=SUCCESS");
        assertThat(output.getAll()).doesNotContain("PRIVATE_", "test-only");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"summary\":\"No issues\",\"findings\":[]}",
            """
            {"summary":"One concern","findings":[{"title":"Repeated checks","severity":"LOW",
            "category":"MAINTAINABILITY","lineNumber":null,"explanation":"The check is duplicated.",
            "suggestedFix":"Extract the check."}]}
            """,
            "{malformed"
    })
    void sendsFullReviewSchemaAndPreservesRawOutput(String output) {
        var schema = reviewSchema.build();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1/interactions"))
                .andExpect(content().json("""
                        {"model":"test-model","input":"Review","store":false,
                         "response_format":{"type":"text","mime_type":"application/json","schema":%s},
                         "generation_config":{"max_output_tokens":4096,"thinking_level":"medium"}}
                        """.formatted(schema), JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"status":"completed","steps":[{"type":"model_output",
                        "content":[{"type":"text","text":%s}]}]}
                        """.formatted(mapper.writeValueAsString(output)), MediaType.APPLICATION_JSON));

        assertThat(service.generateJson("Review", schema)).isEqualTo(output);
        server.verify();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"null", "{}", "[]", "\"private-schema\""})
    void rejectsInvalidSchemasBeforeSending(String json, CapturedOutput output) {
        var schema = json == null ? null : mapper.readTree(json);

        var failure = assertThrows(IllegalArgumentException.class, () -> service.generateJson("Review", schema));
        assertThat(failure).hasMessage("Schema must be a non-empty JSON object");
        assertThat(output.getAll()).doesNotContain("Gemini request model=");
        server.verify();
    }

    @Test
    void omitsPromptAndSchemaFromStructuredRequestDiagnostics() {
        var format = new GeminiRequest.ResponseFormat("text", "application/json", reviewSchema.build());
        var request = new GeminiRequest("test-model", "private-source", false, format,
                new GeminiRequest.GenerationConfig(4096, "medium"));

        assertThat(request.toString()).isEqualTo("GeminiRequest[model=test-model, store=false]");
    }

    @ParameterizedTest
    @CsvSource({"400,API_ERROR", "429,RATE_LIMITED", "500,API_ERROR", "504,TIMEOUT"})
    void reportsStructuredHttpFailuresWithoutFallback(int status, GeminiException.Reason reason) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("private-body"));
        assertThat(assertJsonFailure(reason).getStatusCode()).isEqualTo(status);
    }

    @Test
    void reportsStructuredReadTimeout(CapturedOutput output) {
        server.expect(anything()).andRespond(withException(new SocketTimeoutException("private-body")));
        assertJsonFailure(TIMEOUT);
        assertThat(event(output)).contains("WARN", "mode=JSON outcome=FAILURE httpStatus=na", "reason=TIMEOUT");
        assertThat(output.getAll()).doesNotContain("private-body", "private-source");
    }

    @Test
    void reportsStructuredConnectionFailure() {
        server.expect(anything()).andRespond(withException(new ConnectException("private-body")));
        assertJsonFailure(NETWORK_ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{malformed", """
            {"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":""}]}]}
            """})
    void rejectsInvalidStructuredResponseEnvelope(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertJsonFailure(INVALID_RESPONSE);
    }

    @Test
    void rejectsIncompleteInteractionWithPartialJson() {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"incomplete","steps":[{"type":"model_output","content":[{"type":"text","text":"{"}]}]}
                """, MediaType.APPLICATION_JSON));
        assertJsonFailure(API_ERROR);
    }

    private GeminiException assertJsonFailure(GeminiException.Reason reason) {
        var failure = assertThrows(GeminiException.class,
                () -> service.generateJson("private-source", reviewSchema.build()));
        assertThat(failure.getReason()).isEqualTo(reason);
        assertThat(failure).hasNoCause().hasMessageNotContaining("test-only")
                .hasMessageNotContaining("private-body").hasMessageNotContaining("private-source");
        server.verify();
        return failure;
    }

    @ParameterizedTest
    @CsvSource({"400,API_ERROR", "401,API_ERROR", "403,API_ERROR", "408,TIMEOUT", "429,RATE_LIMITED",
            "500,API_ERROR", "503,API_ERROR", "504,TIMEOUT"})
    void reportsHttpFailuresWithoutLeakingBodiesOrRetrying(int status, GeminiException.Reason reason,
                                                           CapturedOutput output) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("test-only"));
        var failure = assertFailure(reason);
        assertThat(failure.getStatusCode()).isEqualTo(status);
        assertThat(event(output)).contains("WARN", "outcome=FAILURE httpStatus=" + status,
                "interactionStatus=na", "reason=" + reason);
        assertThat(output.getAll()).doesNotContain("test-only");
    }

    @Test
    void identifiesTimeouts() {
        server.expect(anything()).andRespond(withException(new HttpTimeoutException("test-only")));
        assertFailure(TIMEOUT);
    }

    @Test
    void identifiesConnectTimeouts() {
        server.expect(anything()).andRespond(withException(new HttpConnectTimeoutException("test-only")));
        assertFailure(TIMEOUT);
    }

    @Test
    void identifiesWrappedTimeouts() {
        server.expect(anything()).andRespond(withException(new IOException(new TimeoutException("test-only"))));
        assertFailure(TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void classifiesResponseBodyReadFailures(boolean timeout, CapturedOutput output) throws IOException {
        var stream = mock(InputStream.class);
        IOException error = timeout ? new SocketTimeoutException("test-only") : new IOException("test-only");
        when(stream.read()).thenThrow(error);
        var response = new MockClientHttpResponse(stream, HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        server.expect(anything()).andRespond(request -> response);
        assertThat(assertFailure(timeout ? TIMEOUT : NETWORK_ERROR).getStatusCode()).isNull();
        assertThat(event(output)).contains("WARN", "httpStatus=200 interactionStatus=na",
                "reason=" + (timeout ? TIMEOUT : NETWORK_ERROR));
        assertThat(output.getAll()).doesNotContain("test-only");
    }

    @Test
    void rejectsUnsupportedResponseType(CapturedOutput output) {
        server.expect(anything()).andRespond(withSuccess("test-only", MediaType.TEXT_PLAIN));
        assertFailure(INVALID_RESPONSE);
        assertThat(event(output)).contains("WARN", "httpStatus=200 interactionStatus=na", "reason=INVALID_RESPONSE");
        assertThat(output.getAll()).doesNotContain("test-only");
    }

    @Test
    void preservesUnexpectedFailureWithoutLoggingItsMessage(CapturedOutput output) {
        var failure = new IllegalStateException("PRIVATE_UNEXPECTED");
        server.expect(anything()).andRespond(request -> { throw failure; });
        assertThat(assertThrows(IllegalStateException.class, () -> service.generateText("PRIVATE_INPUT")))
                .isSameAs(failure);
        server.verify();
        assertThat(event(output)).contains("WARN", "outcome=FAILURE httpStatus=na", "reason=UNEXPECTED");
        assertThat(output.getAll()).doesNotContain("PRIVATE_");
    }

    @Test
    void identifiesConnectionFailures() {
        server.expect(anything()).andRespond(withException(new ConnectException("test-only")));
        assertFailure(NETWORK_ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {"failed", "cancelled", "incomplete", "in_progress", "requires_action", "requires_continuation"})
    void reportsUnsuccessfulInteractionsEvenWithPartialText(String status, CapturedOutput output) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"%s","usage":{"total_thought_tokens":44},
                 "steps":[{"type":"model_output","content":[{"type":"text","text":"test-only"}]}]}
                """.formatted(status), MediaType.APPLICATION_JSON));
        assertThat(assertFailure(API_ERROR).getStatusCode()).isNull();
        assertThat(event(output)).contains("WARN", "outcome=FAILURE httpStatus=200 interactionStatus=" + status,
                "thoughtTokens=44", "reason=API_ERROR");
        assertThat(output.getAll()).doesNotContain("test-only");
    }

    @Test
    void reportsFailedInteractionWithoutSteps() {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"failed","error":{"message":"test-only"}}
                """, MediaType.APPLICATION_JSON));
        assertThat(assertFailure(API_ERROR).getStatusCode()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "test-only", "{\"steps\":[", "{}", "{\"status\":null}", "{\"status\":\" \"}", """
            {"status":"test-only","steps":[{"type":"model_output","content":[{"type":"text","text":"partial"}]}]}
            """, """
            {"status":"completed","steps":[]}
            """, """
            {"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":" "}]}]}
            """
    })
    void rejectsMalformedIncompleteOrEmptyResponses(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertFailure(INVALID_RESPONSE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "{}", "{\"type\":\" \"}", "{\"type\":\"model_output\"}",
            "{\"type\":\"model_output\",\"content\":null}", "{\"type\":\"model_output\",\"content\":[]}"
    })
    void rejectsMalformedStepsAfterValidOutput(String step) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","steps":[
                  {"type":"model_output","content":[{"type":"text","text":"test-only"}]},%s
                ]}
                """.formatted(step), MediaType.APPLICATION_JSON));
        assertFailure(INVALID_RESPONSE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "{}", "{\"type\":\" \"}", "{\"type\":\"text\"}", "{\"type\":\"text\",\"text\":null}"
    })
    void rejectsMalformedPartsAlongsideValidText(String part) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","steps":[{"type":"model_output","content":[
                  {"type":"text","text":"test-only"},%s
                ]}]}
                """.formatted(part), MediaType.APPLICATION_JSON));
        assertFailure(INVALID_RESPONSE);
    }

    @Test
    void preservesWhitespaceAndOrderAcrossModelOutputs() {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","steps":[
                  {"type":"model_output","content":[{"type":"text","text":" Hello"},{"type":"text","text":"  "}]},
                  {"type":"thought"},
                  {"type":"model_output","content":[{"type":"text","text":"world "}]}
                ]}
                """, MediaType.APPLICATION_JSON));
        assertThat(service.generateText("prompt")).isEqualTo(" Hello  world ");
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite"})
    void logsOnlyValidatedUsageAndConfiguredModel(String model, CapturedOutput output) {
        configureService(model);
        String body = """
                {"model":"PRIVATE_REMOTE","status":"completed","usage":{"total_input_tokens":7,
                 "total_output_tokens":2,"total_thought_tokens":0,"total_tokens":12,"extra":"PRIVATE_EXTRA"},
                 "steps":[{"type":"thought","content":[{"type":"text","text":"PRIVATE_THOUGHT"}]},
                          {"type":"model_output","content":[{"type":"text","text":"PRIVATE_RESULT"}]}]}
                """;
        server.expect(anything()).andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                .header("X-Trace", "PRIVATE_HEADER").body(body));
        assertThat(service.generateText("PRIVATE_PROMPT")).isEqualTo("PRIVATE_RESULT");
        server.verify();
        assertThat(event(output)).contains("INFO", "model=" + model + " mode=TEXT outcome=SUCCESS httpStatus=201",
                "inputTokens=7 outputTokens=2 thoughtTokens=0 totalTokens=12 reason=na");
        assertThat(output.getAll()).doesNotContain("PRIVATE_", "test-only", "X-Trace", "x-goog-api-key");
        assertThat(mapper.readValue(body, GeminiResponse.class).toString()).isEqualTo("GeminiResponse[redacted]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "false", "\"PRIVATE_USAGE\"", "45", "{}"})
    void ignoresUnusableUsage(String usage, CapturedOutput output) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","usage":%s,"steps":[{"type":"model_output",
                "content":[{"type":"text","text":"PRIVATE_RESULT"}]}]}
                """.formatted(usage), MediaType.APPLICATION_JSON));
        assertThat(service.generateText("PRIVATE_PROMPT")).isEqualTo("PRIVATE_RESULT");
        server.verify();
        assertThat(event(output)).contains("inputTokens=na outputTokens=na thoughtTokens=na totalTokens=na");
        assertThat(output.getAll()).doesNotContain("PRIVATE_");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "-1", "1.5", "1.0", "\"615\"", "true", "[]", "{}", "2147483648",
            "999999999999999999999999999", "\"PRIVATE_VALUE\\r\\nFORGED\""})
    void ignoresOnlyInvalidCounters(String counter, CapturedOutput output) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","usage":{"total_input_tokens":%s,"total_output_tokens":17},
                 "steps":[{"type":"model_output","content":[{"type":"text","text":"{}"}]}]}
                """.formatted(counter), MediaType.APPLICATION_JSON));
        assertThat(service.generateJson("PRIVATE_PROMPT", reviewSchema.build())).isEqualTo("{}");
        server.verify();
        assertThat(event(output)).contains("mode=JSON outcome=SUCCESS", "inputTokens=na outputTokens=17");
        assertThat(output.getAll()).doesNotContain("PRIVATE_", "FORGED");
    }

    @Test
    void excludesUntrustedLabelsAndErrorDetails(CapturedOutput output) {
        String model = "PRIVATE_MODEL\r\nFORGED";
        configureService(model);
        server.expect(content().json("""
                {"model":"PRIVATE_MODEL\\r\\nFORGED","input":"prompt","store":false}
                """, JsonCompareMode.STRICT)).andRespond(withSuccess("""
                {"status":"PRIVATE_STATUS\\r\\nFORGED","errors":[{"code":"PRIVATE_URI","message":"PRIVATE_MESSAGE"}],
                 "continuation_token":"PRIVATE_TOKEN"}
                """, MediaType.APPLICATION_JSON));
        assertFailure(INVALID_RESPONSE);
        assertThat(event(output)).contains("model=unknown", "interactionStatus=unknown", "reason=INVALID_RESPONSE");
        assertThat(output.getAll()).doesNotContain("PRIVATE_", "FORGED");
    }

    @Test
    void transportFailureCannotInheritEarlierResponse(CapturedOutput output) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"completed","usage":{"total_tokens":123},"steps":[{"type":"model_output",
                 "content":[{"type":"text","text":"OK"}]}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(anything()).andRespond(withException(new ConnectException("PRIVATE_FAILURE")));
        assertThat(service.generateText("first")).isEqualTo("OK");
        assertFailure(NETWORK_ERROR);
        var events = output.getAll().lines().filter(line -> line.contains("Gemini request model=")).toList();
        assertThat(events).hasSize(2);
        assertThat(events.getFirst()).contains("httpStatus=200", "totalTokens=123");
        assertThat(events.getLast()).contains("WARN", "httpStatus=na interactionStatus=na", "totalTokens=na reason=NETWORK_ERROR");
        assertThat(output.getAll()).doesNotContain("PRIVATE_");
    }

    private String event(CapturedOutput output) {
        var events = output.getAll().lines().filter(line -> line.contains("Gemini request model=")).toList();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst()).containsPattern(" durationMs=[0-9]+ ");
        return events.getFirst();
    }

    private GeminiException assertFailure(GeminiException.Reason reason) {
        var failure = assertThrows(GeminiException.class, () -> service.generateText("prompt"));
        assertThat(failure.getReason()).isEqualTo(reason);
        assertThat(failure).hasNoCause().hasMessageNotContaining("test-only");
        server.verify();
        return failure;
    }
}
