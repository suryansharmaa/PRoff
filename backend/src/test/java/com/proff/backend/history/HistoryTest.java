package com.proff.backend.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.proff.backend.gemini.GeminiService;
import com.proff.backend.review.dto.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class HistoryTest {

    @Autowired
    ReviewStore store;

    @Autowired
    HistoryController history;

    @MockitoBean
    GeminiService gemini;

    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext ctx, @Autowired FilterChainProxy security) {
        mvc = MockMvcBuilders.webAppContextSetup(ctx).addFilters(security).build();
    }

    @Test
    void persistsOnlyReviewResultAndEnforcesOwnerBoundaries() throws Exception {
        when(gemini.generateJson(anyString(), any())).thenReturn("""
            {"summary":"No findings","findings":[]}
            """);
        mvc.perform(
            post("/api/reviews")
                .contentType("application/json")
                .content("{\"language\":\"Java\",\"code\":\"PRIVATE_SOURCE\"}")
        ).andExpect(status().isOk());
        mvc.perform(get("/api/history"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].result.summary").value("No findings"))
            .andExpect(jsonPath("$[0].code").doesNotExist());
        var entry = history.history(null, 0).getFirst();
        assertThat(entry.pullNumber()).isNull();
        assertThat(entry.toString()).doesNotContain("PRIVATE_SOURCE");
        assertThat(history.history(() -> "other", 0)).isEmpty();
        assertThat(
            history
                .delete(() -> "other", entry.id())
                .getStatusCode()
                .value()
        ).isEqualTo(404);
        mvc.perform(delete("/api/history/" + entry.id())).andExpect(status().isForbidden());
        assertThat(history.delete(null, entry.id()).getStatusCode().value()).isEqualTo(204);
        assertThat(history.history(null, 0)).isEmpty();
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void filtersBeforePaginationAndCountsOnlyOwnedResults() throws Exception {
        var clean = new ReviewResponse("No findings", List.of());
        for (int i = 0; i < 21; i++) {
            history.recordManual(new HistoryController.Completed("local", "Java", clean));
        }
        history.recordManual(new HistoryController.Completed("other", "Java", clean));
        store.save(new ReviewEntry("local", "Diff", "owner/sample", 1, "example"));
        mvc.perform(get("/api/history/stats"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(22))
            .andExpect(jsonPath("$.reviewed").value(21)).andExpect(jsonPath("$.pullRequests").value(1));
        mvc.perform(get("/api/history/search?source=manual&page=1&q=FINDINGS"))
            .andExpect(jsonPath("$.total").value(21)).andExpect(jsonPath("$.pages").value(2))
            .andExpect(jsonPath("$.rows.length()").value(1));
        mvc.perform(get("/api/history/search?source=github&q=sample"))
            .andExpect(jsonPath("$.rows[0].state").value("QUEUED"));
        mvc.perform(get("/api/history/search?page=-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/history/search?source=unknown")).andExpect(status().isBadRequest());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void persistsThroughHttpAndDeletesOnlyWithSessionCsrf() throws Exception {
        var session = new org.springframework.mock.web.MockHttpSession();
        var start = mvc.perform(get("/api/session").session(session)).andReturn();
        var csrf = new tools.jackson.databind.ObjectMapper().readTree(start.getResponse().getContentAsString())
            .get("csrf").stringValue();
        String marker = UUID.randomUUID().toString();
        when(gemini.generateJson(anyString(), any())).thenReturn("""
            {"summary":"%s","findings":[]}
            """.formatted(marker));
        mvc.perform(post("/api/reviews").session(session).header("Origin", "http://localhost").header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{\"language\":\"Java\",\"code\":\"int x = 1;\"}"))
            .andExpect(status().isOk());
        var page = history.search(null, 0, "manual", marker).getBody();
        assertThat(page.total()).isEqualTo(1);
        var id = page.rows().getFirst().id();
        mvc.perform(delete("/api/history/" + id).session(session)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/history/" + id).session(session).header("X-CSRF-TOKEN", csrf))
            .andExpect(status().isNoContent());
        assertThat(store.findById(id)).isEmpty();
    }

    @Test
    void invalidGeneratedLinesNeverReachHistory() throws Exception {
        long before = store.count();
        when(gemini.generateJson(anyString(), any())).thenReturn("""
            {"summary":"Bad line","findings":[{"title":"Issue","category":"BUG","severity":"HIGH",
             "lineNumber":2,"explanation":"Invalid position","suggestedFix":"Fix"}]}
            """);
        mvc.perform(post("/api/reviews").contentType("application/json")
            .content("{\"language\":\"Java\",\"code\":\"int n;\"}"))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("INVALID_REVIEW_RESPONSE"));
        verify(gemini, times(1)).generateJson(anyString(), any());
        assertThat(store.count()).isEqualTo(before);
    }

    @Test
    void rejectsInvalidInputWithoutSavingOrCallingAI() throws Exception {
        long before = store.count();
        mvc.perform(post("/api/reviews").contentType("application/json").content("{}")).andExpect(
            status().isBadRequest()
        );
        verifyNoInteractions(gemini);
        assertThat(store.count()).isEqualTo(before);
    }

    @Test
    void browserSubmissionNeedsCsrfEvenOnLoopback() throws Exception {
        mvc.perform(post("/api/reviews").header("Origin", "https://untrusted.invalid")
            .contentType("application/json").content("{\"language\":\"Java\",\"code\":\"int n;\"}"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(gemini);
    }

    @Test
    void localSessionHasCsrfAndRejectsUnknownHosts() throws Exception {
        mvc.perform(get("/api/session"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.csrf").isNotEmpty())
            .andExpect(jsonPath("$.github").value(false));
        mvc.perform(
            get("/api/history").with(req -> {
                req.setServerName("not-local.invalid");
                return req;
            })
        ).andExpect(status().isForbidden());
    }

    @Test
    void additiveSqlMigrationsApplyCleanlyOnH2PostgreSqlMode() throws Exception {
        try (var conn = java.sql.DriverManager.getConnection("jdbc:h2:mem:migration_check;MODE=PostgreSQL", "sa", "");
             var stmt = conn.createStatement()) {
            stmt.execute("""
                CREATE TABLE review_entry (
                    id uuid PRIMARY KEY,
                    owner_id varchar(255) NOT NULL,
                    created_at timestamp with time zone NOT NULL,
                    language varchar(255),
                    repository varchar(255),
                    pull_number integer,
                    job_key varchar(255) UNIQUE,
                    state varchar(255),
                    result text
                )
                """);
            var migration = new org.springframework.core.io.ClassPathResource("db/002-worker-diagnostics.sql");
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(conn, migration);
            // Re-running must be idempotent.
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(conn, migration);
        }
    }
}
