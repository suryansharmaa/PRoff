package com.proff.backend.github;

import com.proff.backend.history.*;
import com.proff.backend.review.*;
import com.proff.backend.review.dto.ReviewRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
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
    private final java.util.List<String> allowedOwners;

    ReviewWorker(
        GitHubClient github,
        Connections connections,
        ReviewStore jobs,
        ReviewService reviews,
        ObjectMapper mapper,
        @org.springframework.beans.factory.annotation.Value("${GITHUB_USER_IDS}") String owners
    ) {
        this.github = github;
        this.connections = connections;
        this.jobs = jobs;
        this.reviews = reviews;
        this.mapper = mapper;
        this.allowedOwners = java.util.List.of(owners.split(","));
    }

    @Scheduled(fixedDelay = 6000)
    void next() {
        jobs.markInterrupted(java.time.Instant.now().minusSeconds(3600));
        var job = jobs.findFirstByStateOrderByCreatedAtAsc("QUEUED").orElse(null);
        if (job == null || jobs.claim(job.id()) != 1) return;
        try {
            run(job);
        } catch (InvalidReviewRequestException ex) {
            job.finish("SKIPPED", null);
        } catch (Exception ex) {
            job.finish("FAILED", null);
        }
        jobs.save(job);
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
            repo == null || !allowedOwners.contains(repo.ownerId) ||
            !repo.enabled ||
            !repo.ownerId.equals(job.ownerId()) ||
            !repo.fullName.equals(job.repository())
        ) return;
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
            job.finish("POST_FAILED", json);
        }
    }
}
