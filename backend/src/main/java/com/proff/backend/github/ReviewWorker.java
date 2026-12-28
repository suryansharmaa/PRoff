package com.proff.backend.github;

import com.proff.backend.GitHubUserIds;
import com.proff.backend.gemini.GeminiException;
import com.proff.backend.history.*;
import com.proff.backend.review.*;
import com.proff.backend.review.dto.ReviewRequest;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.*;

@Component
@Profile("github")
@EnableScheduling
class ReviewWorker {

    private final GitHubClient github;
    private final Connections connections;
    private final ReviewStore jobs;
    private final ReviewService reviews;
    private final ObjectMapper mapper;
    private final Set<String> allowedOwners;

    ReviewWorker(
        GitHubClient github,
        Connections connections,
        ReviewStore jobs,
        ReviewService reviews,
        ObjectMapper mapper,
        @org.springframework.beans.factory.annotation.Value("${GITHUB_USER_IDS:}") String owners
    ) {
        this.github = github;
        this.connections = connections;
        this.jobs = jobs;
        this.reviews = reviews;
        this.mapper = mapper;
        this.allowedOwners = GitHubUserIds.parseOptional(owners);
    }

    @Scheduled(fixedDelay = 6000)
    void next() {
        Instant now = Instant.now();
        jobs.markInterrupted(now.minusSeconds(3600));
        var job = jobs.findFirstByStateOrderByCreatedAtAsc("QUEUED").orElse(null);
        if (job == null || jobs.claim(job.id(), now) != 1) return;
        job.markStarted(now);
        try {
            run(job);
        } catch (InvalidReviewRequestException ex) {
            job.finish("SKIPPED", null);
        } catch (Exception ex) {
            job.finish("FAILED", null, classifyError(ex));
        }
        jobs.save(job);
    }

    static String classifyError(Exception ex) {
        if (ex instanceof GeminiException gemini) {
            return switch (gemini.getReason()) {
                case RATE_LIMITED -> "RATE_LIMITED";
                case TIMEOUT -> "TIMEOUT";
                case API_ERROR, NETWORK_ERROR, INVALID_RESPONSE -> "UPSTREAM_ERROR";
            };
        }
        if (ex instanceof HttpClientErrorException.Unauthorized || ex instanceof HttpClientErrorException.Forbidden) {
            return "AUTH_FAILED";
        }
        if (ex instanceof HttpClientErrorException.TooManyRequests) {
            return "RATE_LIMITED";
        }
        if (ex instanceof HttpStatusCodeException) {
            return "UPSTREAM_ERROR";
        }
        if (ex instanceof ResourceAccessException access) {
            if (access.contains(HttpTimeoutException.class) || access.contains(SocketTimeoutException.class)
                    || access.contains(TimeoutException.class)) {
                return "TIMEOUT";
            }
            return "UPSTREAM_ERROR";
        }
        return "INTERNAL_ERROR";
    }

    private boolean current(JsonNode pull, Connection repo, String sha) {
        return (
            sha.equals(pull.at("/head/sha").asString("")) &&
            "open".equals(pull.path("state").asString("")) &&
            !pull.path("draft").asBoolean(true) &&
            repo.repoId == pull.at("/base/repo/id").asLong(0) &&
            "public".equals(pull.at("/base/repo/visibility").asString("")) &&
            "public".equals(pull.at("/head/repo/visibility").asString("")) &&
            repo.ownerId.equals(pull.at("/base/repo/owner/id").asString(""))
        );
    }

    private void run(ReviewEntry job) throws Exception {
        job.finish("SKIPPED", null);
        String[] key = job.jobKey().split(":");
        String sha = key[2];
        var repo = connections.findById(Long.parseLong(key[0])).orElse(null);
        if (
            repo == null || (!allowedOwners.isEmpty() && !allowedOwners.contains(repo.ownerId)) ||
            !repo.enabled ||
            !repo.ownerId.equals(job.ownerId()) ||
            !repo.fullName.equals(job.repository())
        ) return;
        if (job.pullNumber() == null || job.pullNumber() < 1) return;
        String token = github.installationToken(repo);
        String path = "/repos/" + repo.fullName + "/pulls/" + job.pullNumber();
        var pull = github.get(path, token);
        int count = pull.path("changed_files").asInt(0);
        if (count < 1 || count > 25 || !current(pull, repo, sha)) return;
        var files = github.get(path + "/files?per_page=25", token);
        if (files.size() != count || !current(github.get(path, token), repo, sha)) return;
        Patch patch;
        try {
            patch = Patch.parse(files);
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (patch.additions().isEmpty()) return;
        var connected = connections.findById(repo.repoId).orElse(null);
        if (connected == null || !connected.enabled || connected.installation != repo.installation ||
            !connected.ownerId.equals(repo.ownerId) || !connected.fullName.equals(repo.fullName)) return;
        var review = reviews.review(new ReviewRequest("Unified diff", patch.source()));
        String json = mapper.writeValueAsString(review);
        job.finish("COMPLETE", json);
        var comments = patch.comments(review);
        if (!repo.publish || comments.isEmpty()) return;
        try {
            var active = connections.findById(repo.repoId).orElse(null);
            if (
                active == null ||
                !active.enabled || !active.fullName.equals(repo.fullName) || !active.publish ||
                active.installation != repo.installation ||
                !active.ownerId.equals(repo.ownerId) ||
                !current(github.get(path, token), repo, sha)
            ) return;
            github.publish(path, token, sha, comments);
            job.finish("POSTED", json);
        } catch (Exception ex) {
            job.finish("POST_FAILED", json, classifyError(ex));
        }
    }
}
