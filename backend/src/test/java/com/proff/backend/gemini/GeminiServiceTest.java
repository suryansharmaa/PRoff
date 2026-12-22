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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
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

class GeminiServiceTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ReviewResponseSchema reviewSchema = new ReviewResponseSchema(mapper);
    private MockRestServiceServer server;
    private GeminiService service;

    @BeforeEach
    void setUp() {
        var properties = new GeminiProperties("test-only", "test-model");
        var builder = GeminiConfiguration.configure(RestClient.builder(), properties);
        server = MockRestServiceServer.bindTo(builder).build();
        service = new GeminiService(builder.build(), properties);
    }

    @Test
    void sendsStatelessRequestAndReturnsOnlyModelText() {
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
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void rejectsBlankPromptsLocally(String prompt) {
        assertThrows(IllegalArgumentException.class, () -> service.generateText(prompt));
        assertThrows(IllegalArgumentException.class, () -> service.generateJson(prompt, reviewSchema.build()));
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
                          "generation_config":{"max_output_tokens":4096}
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
                         "generation_config":{"max_output_tokens":4096}}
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
    void rejectsInvalidSchemasBeforeSending(String json) {
        var schema = json == null ? null : mapper.readTree(json);

        var failure = assertThrows(IllegalArgumentException.class, () -> service.generateJson("Review", schema));
        assertThat(failure).hasMessage("Schema must be a non-empty JSON object");
        server.verify();
    }

    @Test
    void omitsPromptAndSchemaFromStructuredRequestDiagnostics() {
        var format = new GeminiRequest.ResponseFormat("text", "application/json", reviewSchema.build());
        var request = new GeminiRequest("test-model", "private-source", false, format,
                new GeminiRequest.GenerationConfig(4096));

        assertThat(request.toString()).isEqualTo("GeminiRequest[model=test-model, store=false]");
    }

    @ParameterizedTest
    @CsvSource({"400,API_ERROR", "429,RATE_LIMITED", "500,API_ERROR", "504,TIMEOUT"})
    void reportsStructuredHttpFailuresWithoutFallback(int status, GeminiException.Reason reason) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("private-body"));
        assertThat(assertJsonFailure(reason).getStatusCode()).isEqualTo(status);
    }

    @Test
    void reportsStructuredReadTimeout() {
        server.expect(anything()).andRespond(withException(new SocketTimeoutException("private-body")));
        assertJsonFailure(TIMEOUT);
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
    @CsvSource({"400,API_ERROR", "403,API_ERROR", "408,TIMEOUT", "429,RATE_LIMITED", "503,API_ERROR", "504,TIMEOUT"})
    void reportsHttpFailuresWithoutLeakingBodiesOrRetrying(int status, GeminiException.Reason reason) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("test-only"));
        var failure = assertFailure(reason);
        assertThat(failure.getStatusCode()).isEqualTo(status);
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
    void classifiesResponseBodyReadFailures(boolean timeout) throws IOException {
        var stream = mock(InputStream.class);
        IOException error = timeout ? new SocketTimeoutException("test-only") : new IOException("test-only");
        when(stream.read()).thenThrow(error);
        var response = new MockClientHttpResponse(stream, HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        server.expect(anything()).andRespond(request -> response);
        assertThat(assertFailure(timeout ? TIMEOUT : NETWORK_ERROR).getStatusCode()).isNull();
    }

    @Test
    void rejectsUnsupportedResponseType() {
        server.expect(anything()).andRespond(withSuccess("test-only", MediaType.TEXT_PLAIN));
        assertFailure(INVALID_RESPONSE);
    }

    @Test
    void identifiesConnectionFailures() {
        server.expect(anything()).andRespond(withException(new ConnectException("test-only")));
        assertFailure(NETWORK_ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {"failed", "cancelled", "incomplete", "in_progress", "requires_action", "requires_continuation"})
    void reportsUnsuccessfulInteractionsEvenWithPartialText(String status) {
        server.expect(anything()).andRespond(withSuccess("""
                {"status":"%s","steps":[{"type":"model_output","content":[{"type":"text","text":"test-only"}]}]}
                """.formatted(status), MediaType.APPLICATION_JSON));
        assertThat(assertFailure(API_ERROR).getStatusCode()).isNull();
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

    private GeminiException assertFailure(GeminiException.Reason reason) {
        var failure = assertThrows(GeminiException.class, () -> service.generateText("prompt"));
        assertThat(failure.getReason()).isEqualTo(reason);
        assertThat(failure).hasNoCause().hasMessageNotContaining("test-only");
        server.verify();
        return failure;
    }
}
