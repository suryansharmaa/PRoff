package com.proff.backend.github;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.proff.backend.history.*;
import com.proff.backend.review.ReviewService;
import com.proff.backend.review.dto.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    properties = {
        "GITHUB_CLIENT_ID=demo",
        "GITHUB_CLIENT_SECRET=demo",
        "GITHUB_USER_IDS=45",
        "proff.github.webhook-secret=01234567890123456789012345678901",
        "proff.github.slug=demo",
    }
)
@ActiveProfiles("github")
class GitHubFlowTest {

    @Autowired
    ObjectMapper mapper;

    @Autowired
    Connections connections;

    @Autowired
    ReviewStore jobs;

    @MockitoBean
    GitHubClient github;

    @MockitoBean
    ReviewService reviews;

    @MockitoBean
    ReviewWorker scheduled;

    MockMvc mvc;
    static final String SHA = "a".repeat(40);
    static final String DATA = """
    {"action":"opened","number":2,"installation":{"id":11},
     "repository":{"id":1,"full_name":"me/sample","visibility":"public","owner":{"id":45}},
     "pull_request":{"draft":false,"head":{"sha":"%s"}}}
    """.formatted(SHA);

    @BeforeEach
    void setup(@Autowired WebApplicationContext ctx, @Autowired FilterChainProxy filter) {
        mvc = MockMvcBuilders.webAppContextSetup(ctx).addFilters(filter).build();
        connections.deleteAll();
        jobs.deleteAll();
        connections.save(new Connection(new GitHubClient.Repo(1, 11, "me/sample"), "45", true));
    }

    @Test
    void protectedEndpointsRequireSignIn() throws Exception {
        mvc.perform(get("/api/history")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reviews").contentType("application/json").content("{}")).andExpect(
            status().isForbidden()
        );
        mvc.perform(get("/oauth2/authorization/github"))
            .andExpect(status().is3xxRedirection())
            .andExpect(
                header().string(
                    "Location",
                    org.hamcrest.Matchers.startsWith("https://github.com/login/oauth/authorize")
                )
            );
    }

    int deliver(String data, String signed) throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("01234567890123456789012345678901".getBytes(), "HmacSHA256"));
        String sig =
            "sha256=" + HexFormat.of().formatHex(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)));
        return mvc
            .perform(
                post("/api/webhooks/github")
                    .header("X-GitHub-Event", "pull_request")
                    .header("X-Hub-Signature-256", sig)
                    .contentType("application/json")
                    .content(data)
            )
            .andReturn()
            .getResponse()
            .getStatus();
    }

    @Test
    void rejectsTamperedEventsAndSkipsPrivateAndDisabledRepos() throws Exception {
        assertThat(deliver(DATA, "changed")).isEqualTo(401);
        String hidden = DATA.replace("public", "private");
        assertThat(deliver(hidden, hidden)).isEqualTo(204);
        connections.deleteAll();
        assertThat(deliver(DATA, DATA)).isEqualTo(204);
        assertThat(jobs.count()).isZero();
    }

    @Test
    void malformedSignedBodyIsRejectedWithoutScheduling() throws Exception {
        assertThat(deliver("{", "{")).isEqualTo(400);
        assertThat(jobs.count()).isZero();
        verifyNoInteractions(github, reviews);
    }

    @Test
    void singleDeliveryAndOnlyVerifiedAddedLineGetsPublished() throws Exception {
        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        assertThat(deliver(DATA, DATA)).isEqualTo(204);
        assertThat(jobs.count()).isOne();
        var pull = mapper.readTree(
            """
            {"state":"open","draft":false,"changed_files":1,
             "base":{"repo":{"id":1,"visibility":"public","owner":{"id":45}}},
             "head":{"repo":{"visibility":"public"},"sha":"%s"}}
            """.formatted(SHA)
        );
        var files = mapper.readTree(
            """
            [{"filename":"A.java","additions":1,"patch":"@@ -8,2 +8,2 @@\\n context\\n-old\\n+bad"}]
            """
        );
        String path = "/repos/me/sample/pulls/2";
        when(github.installationToken(any())).thenReturn("dummy");
        when(github.get(path, "dummy")).thenReturn(pull);
        when(github.get(path + "/files?per_page=25", "dummy")).thenReturn(files);
        when(reviews.review(any())).thenReturn(
            new ReviewResponse("Example", List.of(issue(3), issue(5), issue(null)))
        );
        var worker = new ReviewWorker(github, connections, jobs, reviews, mapper, "45");
        worker.next();
        worker.next();
        verify(reviews, times(1)).review(any());
        verify(github).publish(
            eq(path),
            eq("dummy"),
            eq(SHA),
            argThat(
                lines ->
                    lines.size() == 1 &&
                    lines.getFirst().get("line").equals(9) &&
                    lines.getFirst().get("path").equals("A.java")
            )
        );
        assertThat(jobs.findFirstByStateOrderByCreatedAtAsc("POSTED")).isPresent();
    }

    @Test
    void removingAccountAccessStopsPendingJobsBeforeExternalCalls() throws Exception {
        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        new ReviewWorker(github, connections, jobs, reviews, mapper, "87").next();
        verifyNoInteractions(github, reviews);
        assertThat(jobs.findFirstByStateOrderByCreatedAtAsc("SKIPPED")).isPresent();
    }

    @Test
    void githubSessionExposesLoginModeAndCsrfWithoutCredentials() throws Exception {
        mvc.perform(get("/api/session"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.github").value(true))
            .andExpect(jsonPath("$.login").value(""))
            .andExpect(jsonPath("$.csrf").isNotEmpty())
            .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void staleHeadSkipsDiffAndReview() throws Exception {
        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        when(github.installationToken(any())).thenReturn("dummy");
        when(github.get("/repos/me/sample/pulls/2", "dummy")).thenReturn(mapper.readTree("""
            {"state":"open","draft":false,"changed_files":1,
             "base":{"repo":{"id":1,"visibility":"public","owner":{"id":45}}},
             "head":{"repo":{"visibility":"public"},"sha":"newer"}}
            """));
        new ReviewWorker(github, connections, jobs, reviews, mapper, "45").next();
        verifyNoInteractions(reviews);
        verify(github, never()).publish(any(), any(), any(), any());
        assertThat(jobs.findFirstByStateOrderByCreatedAtAsc("SKIPPED")).isPresent();
    }

    @Test
    void failedJobIsNeverRetried() throws Exception {
        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        when(github.installationToken(any())).thenThrow(new IllegalStateException("SECRET_TOKEN_DETAIL"));
        var worker = new ReviewWorker(github, connections, jobs, reviews, mapper, "45");
        worker.next();
        worker.next();
        verify(github, times(1)).installationToken(any());
        var failed = jobs.findFirstByStateOrderByCreatedAtAsc("FAILED").orElseThrow();
        assertThat(failed.errorCode()).isEqualTo("INTERNAL_ERROR");
        assertThat(failed.startedAt()).isNotNull();
    }

    @Test
    void classifiesSanitizedFailureCodesForFailedAndPostFailedJobs() throws Exception {
        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        var rateLimited = mock(com.proff.backend.gemini.GeminiException.class);
        when(rateLimited.getReason()).thenReturn(com.proff.backend.gemini.GeminiException.Reason.RATE_LIMITED);
        when(github.installationToken(any())).thenThrow(rateLimited);
        new ReviewWorker(github, connections, jobs, reviews, mapper, " 45 , ").next();
        var failed = jobs.findFirstByStateOrderByCreatedAtAsc("FAILED").orElseThrow();
        assertThat(failed.errorCode()).isEqualTo("RATE_LIMITED");
        jobs.deleteAll();

        assertThat(deliver(DATA, DATA)).isEqualTo(202);
        var pull = mapper.readTree("""
            {"state":"open","draft":false,"changed_files":1,
             "base":{"repo":{"id":1,"visibility":"public","owner":{"id":45}}},
             "head":{"repo":{"visibility":"public"},"sha":"%s"}}
            """.formatted(SHA));
        var files = mapper.readTree("""
            [{"filename":"A.java","additions":1,"patch":"@@ -8,2 +8,2 @@\\n context\\n-old\\n+bad"}]
            """);
        String path = "/repos/me/sample/pulls/2";
        reset(github, reviews);
        when(github.installationToken(any())).thenReturn("dummy");
        when(github.get(path, "dummy")).thenReturn(pull);
        when(github.get(path + "/files?per_page=25", "dummy")).thenReturn(files);
        when(reviews.review(any())).thenReturn(new ReviewResponse("Saved", List.of(issue(5))));
        doThrow(org.springframework.web.client.HttpClientErrorException.create(
            org.springframework.http.HttpStatus.FORBIDDEN, "Forbidden",
            org.springframework.http.HttpHeaders.EMPTY, new byte[0], null))
            .when(github).publish(any(), any(), any(), any());
        new ReviewWorker(github, connections, jobs, reviews, mapper, "45").next();
        var postFailed = jobs.findFirstByStateOrderByCreatedAtAsc("POST_FAILED").orElseThrow();
        assertThat(postFailed.errorCode()).isEqualTo("AUTH_FAILED");
    }

    @Test
    void markInterruptedMeasuresFromStartedAtWithLegacyFallback() {
        var now = java.time.Instant.now();
        var recentStart = new ReviewEntry("45", "Diff", "me/sample", 1, "k1");
        recentStart.markStarted(now.minusSeconds(300));
        jobs.saveAndFlush(recentStart);

        var staleStart = new ReviewEntry("45", "Diff", "me/sample", 2, "k2");
        staleStart.markStarted(now.minusSeconds(7200));
        jobs.saveAndFlush(staleStart);

        // Make recentStart look old in createdAt while keeping startedAt recent.
        org.springframework.test.util.ReflectionTestUtils.setField(recentStart, "createdAt", now.minusSeconds(7200));
        jobs.saveAndFlush(recentStart);

        int count = jobs.markInterrupted(now.minusSeconds(3600));
        assertThat(count).isEqualTo(1);
        assertThat(jobs.findById(staleStart.id()).orElseThrow().errorCode()).isEqualTo("INTERRUPTED");
        assertThat(jobs.findById(recentStart.id()).orElseThrow().errorCode()).isNull();

        // Legacy RUNNING row with null startedAt falls back to createdAt.
        var legacy = new ReviewEntry("45", "Diff", "me/sample", 3, "k3");
        org.springframework.test.util.ReflectionTestUtils.setField(legacy, "state", "RUNNING");
        org.springframework.test.util.ReflectionTestUtils.setField(legacy, "createdAt", now.minusSeconds(7200));
        jobs.saveAndFlush(legacy);
        assertThat(jobs.markInterrupted(now.minusSeconds(3600))).isEqualTo(1);
        assertThat(jobs.findById(legacy.id()).orElseThrow().errorCode()).isEqualTo("INTERRUPTED");
    }

    @Test
    void workerGuardsNullPullNumberWithoutThrowing() {
        var entry = new ReviewEntry("45", "Java", "me/sample", null, "1:1:" + SHA);
        jobs.saveAndFlush(entry);
        new ReviewWorker(github, connections, jobs, reviews, mapper, "45").next();
        verifyNoInteractions(github, reviews);
        assertThat(jobs.findFirstByStateOrderByCreatedAtAsc("SKIPPED")).isPresent();
    }

    @Autowired
    org.springframework.security.oauth2.client.registration.ClientRegistrationRepository registrations;

    @Autowired
    org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository clients;

    @Test
    void allowedOwnerCanOnlyConfigureInstalledRepositoriesWithCsrfAndLogout() throws Exception {
        var user = new org.springframework.security.oauth2.core.user.DefaultOAuth2User(
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")),
            Map.of("id", 45, "login", "me"), "id");
        var auth = new org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken(
            user, user.getAuthorities(), "github");
        var session = new org.springframework.mock.web.MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new org.springframework.security.core.context.SecurityContextImpl(auth));
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setSession(session);
        var token = new org.springframework.security.oauth2.core.OAuth2AccessToken(
            org.springframework.security.oauth2.core.OAuth2AccessToken.TokenType.BEARER, "synthetic",
            java.time.Instant.now(), java.time.Instant.now().plusSeconds(300));
        clients.saveAuthorizedClient(new org.springframework.security.oauth2.client.OAuth2AuthorizedClient(
            registrations.findByRegistrationId("github"), "45", token), auth, request,
            new org.springframework.mock.web.MockHttpServletResponse());
        when(github.available("synthetic", "45")).thenReturn(List.of(new GitHubClient.Repo(1, 11, "me/sample")));
        var start = mvc.perform(get("/api/session").session(session)).andExpect(jsonPath("$.allowed").value(true))
            .andExpect(jsonPath("$.login").value("me")).andReturn();
        String csrf = mapper.readTree(start.getResponse().getContentAsString()).get("csrf").stringValue();
        String settings = "{\"enabled\":true,\"publish\":false}";
        mvc.perform(put("/api/repositories/1").session(session).contentType("application/json").content(settings))
            .andExpect(status().isForbidden());
        mvc.perform(put("/api/repositories/2").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content(settings)).andExpect(status().isNotFound());
        mvc.perform(put("/api/repositories/1").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/repositories/1").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content(settings)).andExpect(status().isNoContent());
        mvc.perform(get("/api/repositories").session(session)).andExpect(jsonPath("$[0].publish").value(false));
        mvc.perform(post("/logout").session(session).param("_csrf", csrf)).andExpect(status().is3xxRedirection());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void signedInButUnapprovedAccountCannotReadResults() throws Exception {
        var user = new org.springframework.security.oauth2.core.user.DefaultOAuth2User(
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")),
            Map.of("id", 99, "login", "outside"), "id");
        var auth = new org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken(
            user, user.getAuthorities(), "github");
        var session = new org.springframework.mock.web.MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new org.springframework.security.core.context.SecurityContextImpl(auth));
        mvc.perform(get("/api/history/stats").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/session").session(session)).andExpect(jsonPath("$.allowed").value(false));
    }

    private ReviewFinding issue(Integer n) {
        return new ReviewFinding("Issue", Severity.HIGH, FindingCategory.BUG, n, "Reason", "Fix");
    }

    @Test
    void handlesMultipleHunksAndRejectsTruncatedPatch() {
        var files = mapper.readTree(
            """
            [{"filename":"a.java","additions":2,"patch":"@@ -0,0 +1 @@\\n+abc\\n@@ -14 +15 @@\\n-old\\n+new"}]
            """
        );
        assertThat(Patch.parse(files).additions().get(6).line()).isEqualTo(15);
        assertThatThrownBy(() ->
            Patch.parse(mapper.readTree("[{\"filename\":\"a\",\"additions\":3}]"))
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
