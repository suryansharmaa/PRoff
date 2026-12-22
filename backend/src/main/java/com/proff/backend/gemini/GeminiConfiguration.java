package com.proff.backend.gemini;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GeminiProperties.class)
class GeminiConfiguration {

    @Bean
    RestClient geminiRestClient(GeminiProperties properties) {
        var httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(60));
        return configure(RestClient.builder().requestFactory(factory), properties).build();
    }

    static RestClient.Builder configure(RestClient.Builder builder, GeminiProperties properties) {
        properties.validateKey();
        return builder.baseUrl("https://generativelanguage.googleapis.com")
                .defaultHeader("x-goog-api-key", properties.key());
    }
}
