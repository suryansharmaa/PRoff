package com.proff.backend.gemini;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@ExtendWith(OutputCaptureExtension.class)
class GeminiConfigurationTest {
    private static final String TEST_KEY = "synthetic-marker";

    private ConfigurableApplicationContext start(String key, String model) {
        // Exercise Boot's startup diagnostics without application.properties, .env or JPA.
        var environment = new MockEnvironment()
                .withProperty("spring.config.location", "optional:classpath:/gemini-test-only.properties")
                .withProperty("gemini.api.key", "${GEMINI_API_KEY:}");
        if (key != null) {
            environment.setProperty("GEMINI_API_KEY", key);
        }
        if (model != null) {
            environment.setProperty("gemini.api.model", model);
        }

        var application = new SpringApplication(GeminiConfiguration.class);
        application.setEnvironment(environment);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setRegisterShutdownHook(false);
        return application.run();
    }

    @Test
    void bindsValidPropertiesAndCreatesClient() {
        try (var context = start(TEST_KEY, "test-model")) {
            var properties = context.getBean(GeminiProperties.class);
            assertThat(properties.key()).isEqualTo(TEST_KEY);
            assertThat(properties.model()).isEqualTo("test-model");
            assertThat(properties.toString()).doesNotContain(TEST_KEY);
            assertThat(context.getBean(RestClient.class)).isNotNull();
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", TEST_KEY + "\nvalue", TEST_KEY + "\rvalue", TEST_KEY + "\tvalue",
            TEST_KEY + " value", TEST_KEY + "\u007f", TEST_KEY + "\u2603", "${synthetic-marker}"})
    void rejectsUnsafeKeysWithoutDisclosingThem(String key, CapturedOutput output) {
        var failure = catchThrowable(() -> start(key, "test-model"));
        assertThat(failure).hasRootCauseMessage("Gemini API key is missing or invalid");
        assertNoKeyInCauses(failure);
        assertThat(output.getAll()).contains("Gemini API key is missing or invalid").doesNotContain(TEST_KEY);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void rejectsMissingOrBlankModel(String model, CapturedOutput output) {
        var failure = catchThrowable(() -> start(TEST_KEY, model));
        assertThat(failure).hasStackTraceContaining("model");
        assertNoKeyInCauses(failure);
        assertThat(output.getAll()).doesNotContain(TEST_KEY);
    }

    private static void assertNoKeyInCauses(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            assertThat(cause.toString()).doesNotContain(TEST_KEY);
        }
    }

    @Test
    void omitsPromptFromRequestDiagnostics() {
        var request = new GeminiRequest("test-model", "confidential prompt", false);
        assertThat(request.toString()).doesNotContain("confidential prompt");
    }
}
