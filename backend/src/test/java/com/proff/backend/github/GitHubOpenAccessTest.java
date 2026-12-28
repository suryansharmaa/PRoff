package com.proff.backend.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.proff.backend.history.ReviewStore;
import com.proff.backend.review.ReviewService;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    properties = {
        "GITHUB_CLIENT_ID=demo",
        "GITHUB_CLIENT_SECRET=demo",
        "GITHUB_USER_IDS=",
        "proff.github.webhook-secret=01234567890123456789012345678901",
        "proff.github.slug=demo",
    }
)
@ActiveProfiles("github")
class GitHubOpenAccessTest {
    private static final String SHA = "b".repeat(40);
    private static final String WEBHOOK = """
        {"action":"opened","number":3,"installation":{"id":12},
         "repository":{"id":9,"full_name":"any/sample","visibility":"public","owner":{"id":777}},
         "pull_request":{"draft":false,"head":{"sha":"%s"}}}
        """.formatted(SHA);

    @Autowired
    Connections connections;

    @Autowired
    ReviewStore jobs;

    @Autowired
    ObjectMapper mapper;

    @MockitoBean
    GitHubClient github;

    @MockitoBean
    ReviewService reviews;

    @MockitoBean
    ReviewWorker scheduled;

    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext ctx, @Autowired FilterChainProxy filter) {
        mvc = MockMvcBuilders.webAppContextSetup(ctx).addFilters(filter).build();
        connections.deleteAll();
        jobs.deleteAll();
    }

    @Test
    void allowsAnyAuthenticatedUserWhenAllowlistIsBlankButRejectsAnonymous() throws Exception {
        mvc.perform(get("/api/history/stats")).andExpect(status().isUnauthorized());

        var user = new DefaultOAuth2User(
            List.of(new SimpleGrantedAuthority("ROLE_USER")),
            Map.of("id", 777, "login", "open-user"),
            "id"
        );
        var auth = new OAuth2AuthenticationToken(user, user.getAuthorities(), "github");
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(auth));

        mvc.perform(get("/api/session").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.github").value(true))
            .andExpect(jsonPath("$.allowed").value(true))
            .andExpect(jsonPath("$.login").value("open-user"));
        mvc.perform(get("/api/history/stats").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void webhookAndWorkerAcceptConnectedOwnerWhenAllowlistIsBlank() throws Exception {
        connections.save(new Connection(new GitHubClient.Repo(9, 12, "any/sample"), "777", false));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = "sha256=" + HexFormat.of().formatHex(mac.doFinal(WEBHOOK.getBytes(StandardCharsets.UTF_8)));

        mvc.perform(post("/api/webhooks/github")
                .header("X-GitHub-Event", "pull_request")
                .header("X-Hub-Signature-256", sig)
                .contentType("application/json")
                .content(WEBHOOK))
            .andExpect(status().isAccepted());
        assertThat(jobs.count()).isOne();

        when(github.installationToken(any())).thenReturn("dummy");
        when(github.get("/repos/any/sample/pulls/3", "dummy")).thenReturn(mapper.readTree("""
            {"state":"open","draft":false,"changed_files":1,
             "base":{"repo":{"id":9,"visibility":"public","owner":{"id":777}}},
             "head":{"repo":{"visibility":"public"},"sha":"stale"}}
            """));
        new ReviewWorker(github, connections, jobs, reviews, mapper, "").next();
        verifyNoInteractions(reviews);
        assertThat(jobs.findFirstByStateOrderByCreatedAtAsc("SKIPPED")).isPresent();
    }
}
