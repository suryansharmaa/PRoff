package com.proff.backend.github;

import java.security.KeyPairGenerator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GitHubClientTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://github.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void discoveryRestrictsAppInstallationOwnerAndVisibility() {
        var github = new GitHubClient(17, null, builder.build());
        server.expect(requestTo("https://github.invalid/user/installations?per_page=100&page=1"))
            .andExpect(header("Authorization", "Bearer synthetic"))
            .andRespond(withSuccess("""
                {"installations":[{"id":1,"app_id":17,"account":{"id":45}},
                 {"id":2,"app_id":99,"account":{"id":45}},{"id":3,"app_id":17,"account":{"id":90}}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://github.invalid/user/installations/1/repositories?per_page=100&page=1"))
            .andRespond(withSuccess("""
                {"repositories":[
                  {"id":4,"full_name":"me/sample","visibility":"public","owner":{"id":45}},
                  {"id":5,"full_name":"me/hidden","visibility":"private","owner":{"id":45}},
                  {"id":6,"full_name":"other/sample","visibility":"public","owner":{"id":90}}]}
                """, MediaType.APPLICATION_JSON));
        assertThat(github.available("synthetic", "45"))
            .containsExactly(new GitHubClient.Repo(4, 1, "me/sample"));
        server.verify();
    }

    @Test
    void scopesInstallationTokenToOneRepositoryAndPinsReviewToCommit() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var github = new GitHubClient(17, generator.generateKeyPair().getPrivate(), builder.build());
        var connection = new Connection(new GitHubClient.Repo(4, 1, "me/sample"), "45", true);
        server.expect(requestTo("https://github.invalid/app/installations/1/access_tokens"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(request -> assertThat(request.getHeaders().getFirst("Authorization")
                .matches("Bearer [\\w-]+\\.[\\w-]+\\.[\\w-]+")).isTrue())
            .andExpect(content().json("""
                {"repository_ids":[4],"permissions":{"pull_requests":"write"}}
                """, org.springframework.test.json.JsonCompareMode.STRICT))
            .andRespond(withSuccess("{\"token\":\"fixture\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://github.invalid/repos/me/sample/pulls/5/reviews"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer fixture"))
            .andExpect(content().json("""
                {"event":"COMMENT","commit_id":"abc","comments":[{"line":7,"side":"RIGHT","path":"A.java","body":"Fix"}]}
                """))
            .andRespond(withSuccess());
        github.publish("/repos/me/sample/pulls/5", github.installationToken(connection), "abc",
            List.of(Map.of("line", 7, "side", "RIGHT", "path", "A.java", "body", "Fix")));
        server.verify();
    }

    @Test
    void paginatesUserInstallationsPastFirstHundred() {
        var github = new GitHubClient(17, null, builder.build());
        var firstPage = new StringBuilder("{\"installations\":[");
        for (int i = 0; i < 100; i++) {
            if (i > 0) firstPage.append(',');
            firstPage.append("{\"id\":").append(i + 1).append(",\"app_id\":99,\"account\":{\"id\":45}}");
        }
        firstPage.append("]}");
        server.expect(requestTo("https://github.invalid/user/installations?per_page=100&page=1"))
            .andRespond(withSuccess(firstPage.toString(), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://github.invalid/user/installations?per_page=100&page=2"))
            .andRespond(withSuccess("""
                {"installations":[{"id":101,"app_id":17,"account":{"id":45}}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://github.invalid/user/installations/101/repositories?per_page=100&page=1"))
            .andRespond(withSuccess("""
                {"repositories":[{"id":4,"full_name":"me/second-page","visibility":"public","owner":{"id":45}}]}
                """, MediaType.APPLICATION_JSON));
        assertThat(github.available("synthetic", "45"))
            .containsExactly(new GitHubClient.Repo(4, 101, "me/second-page"));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "null", "{}", "{\"token\":null}", "{\"token\":123}", "{\"token\":\"   \"}" })
    void rejectsMissingOrInvalidInstallationTokenWithSanitizedError(String body) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var github = new GitHubClient(17, generator.generateKeyPair().getPrivate(), builder.build());
        var connection = new Connection(new GitHubClient.Repo(4, 1, "me/sample"), "45", false);
        server.expect(requestTo("https://github.invalid/app/installations/1/access_tokens"))
            .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> github.installationToken(connection))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageStartingWith("GitHub installation token response");
        server.verify();
    }

    @Test
    void loadsPrivateKeyFromInlinePemWithEscapedNewlinesAndFilePathFallback() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var original = generator.generateKeyPair().getPrivate();
        String base64 = java.util.Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(original.getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
        String escaped = pem.replace("\n", "\\n");

        // Inline PEM takes precedence even if path is invalid/missing.
        var fromInline = GitHubClient.loadPrivateKey("missing.pem", escaped);
        assertThat(fromInline.getEncoded()).isEqualTo(original.getEncoded());

        // Falls back to file path when inline PEM is blank.
        java.nio.file.Path tempFile = java.nio.file.Files.createTempFile("proff-test-key-", ".pem");
        try {
            java.nio.file.Files.writeString(tempFile, pem);
            var fromFile = GitHubClient.loadPrivateKey(tempFile.toString(), "   ");
            assertThat(fromFile.getEncoded()).isEqualTo(original.getEncoded());
        } finally {
            java.nio.file.Files.deleteIfExists(tempFile);
        }

        // Fails fast with sanitized message when neither is configured or key is invalid.
        assertThatThrownBy(() -> GitHubClient.loadPrivateKey("", " "))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("GITHUB_PRIVATE_KEY");
        assertThatThrownBy(() -> GitHubClient.loadPrivateKey("", "SECRET_NOT_A_PEM"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageNotContaining("SECRET_NOT_A_PEM");
    }
}
