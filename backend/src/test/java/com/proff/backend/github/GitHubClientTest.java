package com.proff.backend.github;

import java.security.KeyPairGenerator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GitHubClientTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://github.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void discoveryRestrictsAppInstallationOwnerAndVisibility() {
        var github = new GitHubClient(17, null, builder.build());
        server.expect(requestTo("https://github.invalid/user/installations?per_page=100"))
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
}
