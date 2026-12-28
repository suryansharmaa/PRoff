package com.proff.backend.github;

import com.proff.backend.GitHubUserIds;
import com.proff.backend.history.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@Profile("github")
class WebhookController {

    private final SecretKeySpec secret;
    private final ReviewStore jobs;
    private final Connections connections;
    private final ObjectMapper mapper;
    private final Set<String> allowedOwners;

    WebhookController(
        @Value("${proff.github.webhook-secret}") String key,
        ReviewStore jobs,
        Connections connections,
        ObjectMapper mapper,
        @org.springframework.beans.factory.annotation.Value("${GITHUB_USER_IDS:}") String owners
    ) {
        if (key.length() < 32) throw new IllegalArgumentException(
            "Use a strong webhook secret of at least 32 characters"
        );
        secret = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.jobs = jobs;
        this.connections = connections;
        this.mapper = mapper;
        this.allowedOwners = GitHubUserIds.parseOptional(owners);
    }

    @PostMapping("/api/webhooks/github")
    ResponseEntity<Void> receive(HttpServletRequest request) throws IOException, GeneralSecurityException {
        byte[] body = request.getInputStream().readNBytes(1_048_577);
        if (body.length > 1_048_576) return ResponseEntity.status(413).build();
        String sig = request.getHeader("X-Hub-Signature-256");
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(secret);
        if (
            sig == null ||
            !sig.matches("sha256=[0-9a-f]{64}") ||
            !MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(sig.substring(7)))
        ) {
            return ResponseEntity.status(401).build();
        }
        if (
            !"pull_request".equals(request.getHeader("X-GitHub-Event"))
        ) return ResponseEntity.noContent().build();
        tools.jackson.databind.JsonNode event;
        try {
            event = mapper.readTree(body);
        } catch (tools.jackson.core.JacksonException ex) {
            return ResponseEntity.badRequest().build();
        }
        if (event == null || !event.isObject()) return ResponseEntity.badRequest().build();
        var pr = event.path("pull_request");
        String sha = pr.at("/head/sha").asString("");
        int number = event.path("number").asInt(0);
        long id = event.at("/repository/id").asLong(0);
        if (
            !Set.of("opened", "synchronize", "reopened", "ready_for_review").contains(
                event.path("action").asString("")
            ) ||
            pr.path("draft").asBoolean(true) ||
            !sha.matches("[0-9a-f]{40}") ||
            number < 1 ||
            !event.at("/repository/visibility").asString("").equals("public")
        ) {
            return ResponseEntity.noContent().build();
        }
        var repo = connections.findById(id).orElse(null);
        if (
            repo == null || (!allowedOwners.isEmpty() && !allowedOwners.contains(repo.ownerId)) ||
            !repo.enabled ||
            repo.installation != event.at("/installation/id").asLong(0) ||
            !repo.fullName.equals(event.at("/repository/full_name").asString("")) ||
            !repo.ownerId.equals(event.at("/repository/owner/id").asString(""))
        ) {
            return ResponseEntity.noContent().build();
        }
        String key = id + ":" + number + ":" + sha;
        if (jobs.existsByJobKey(key)) return ResponseEntity.noContent().build();
        try {
            jobs.saveAndFlush(new ReviewEntry(repo.ownerId, "Diff", repo.fullName, number, key));
        } catch (DataIntegrityViolationException ex) {
            if (!jobs.existsByJobKey(key)) throw ex;
        }
        return ResponseEntity.accepted().build();
    }
}
