package com.proff.backend.github;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

@Component
@Profile("github")
class GitHubClient {

    private final RestClient api;
    private final PrivateKey key;
    private final long appId;

    GitHubClient(long appId, PrivateKey key, RestClient api) {
        this.appId = appId;
        this.key = key;
        this.api = api;
    }

    @org.springframework.beans.factory.annotation.Autowired
    GitHubClient(
        @Value("${proff.github.app-id}") long appId,
        @Value("${proff.github.private-key:}") String path,
        @Value("${proff.github.private-key-pem:}") String pem
    ) {
        this(appId, loadPrivateKey(path, pem), restClient());
    }

    static PrivateKey loadPrivateKey(String path, String inlinePem) {
        if (inlinePem != null && !inlinePem.isBlank()) {
            return parsePrivateKey(inlinePem.replace("\\n", "\n"));
        }
        if (path != null && !path.isBlank()) {
            try {
                return parsePrivateKey(Files.readString(Path.of(path)));
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to read GitHub App private key file.");
            }
        }
        throw new IllegalStateException("Configure GITHUB_PRIVATE_KEY or GITHUB_PRIVATE_KEY_PATH for GitHub mode.");
    }

    private static PrivateKey parsePrivateKey(String rawPem) {
        try {
            String pem = rawPem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
            if (pem.isEmpty()) {
                throw new IllegalArgumentException("Empty private key.");
            }
            return KeyFactory.getInstance("RSA").generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem))
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid GitHub App private key. Provide an unencrypted PKCS#8 RSA PEM.");
        }
    }

    private static RestClient restClient() {
        var factory = new JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        );
        factory.setReadTimeout(Duration.ofSeconds(15));
        return RestClient.builder()
            .requestFactory(factory)
            .baseUrl("https://api.github.com")
            .defaultHeader("Accept", "application/vnd.github+json")
            .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
            .build();
    }

    record Repo(long id, long installation, String fullName) {}

    // Connect only public repositories personally owned by the signed-in GitHub account.
    List<Repo> available(String userToken, String owner) {
        List<Repo> repos = new ArrayList<>();
        for (int installPage = 1; installPage <= 10; installPage++) {
            var installs = get("/user/installations?per_page=100&page=" + installPage, userToken)
                .path("installations");
            for (var install : installs) {
                long id = install.path("id").asLong();
                if (
                    install.path("app_id").asLong() != appId ||
                    !install.at("/account/id").asString().equals(owner)
                ) continue;
                for (int page = 1; page <= 10; page++) {
                    var list = get(
                        "/user/installations/" + id + "/repositories?per_page=100&page=" + page,
                        userToken
                    ).path("repositories");
                    for (var repo : list) {
                        String name = repo.path("full_name").asString("");
                        if (
                            repo.path("visibility").asString("").equals("public") &&
                            owner.equals(repo.at("/owner/id").asString()) &&
                            name.matches("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")
                        ) {
                            repos.add(new Repo(repo.path("id").asLong(), id, name));
                        }
                    }
                    if (list.size() < 100) break;
                }
            }
            if (!installs.isArray() || installs.size() < 100) break;
        }
        return repos;
    }

    String installationToken(Connection repo) throws GeneralSecurityException {
        long now = Instant.now().getEpochSecond();
        var base64 = Base64.getUrlEncoder().withoutPadding();
        String header = base64.encodeToString(
            "{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)
        );
        String claims = "{\"iat\":" + (now - 60) + ",\"exp\":" + (now + 480) + ",\"iss\":" + appId + "}";
        String input = header + "." + base64.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
        var signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key);
        signer.update(input.getBytes(StandardCharsets.US_ASCII));
        String jwt = input + "." + base64.encodeToString(signer.sign());
        var response = api
            .post()
            .uri("/app/installations/{id}/access_tokens", repo.installation)
            .headers(h -> h.setBearerAuth(jwt))
            .body(
                Map.of(
                    "repository_ids",
                    List.of(repo.repoId),
                    "permissions",
                    Map.of("pull_requests", repo.publish ? "write" : "read")
                )
            )
            .retrieve()
            .body(JsonNode.class);
        if (response == null || !response.isObject()) {
            throw new IllegalStateException("GitHub installation token response was missing.");
        }
        JsonNode token = response.get("token");
        if (token == null || !token.isString() || token.stringValue().isBlank()) {
            throw new IllegalStateException("GitHub installation token response did not contain a valid token.");
        }
        return token.stringValue();
    }

    JsonNode get(String path, String token) {
        return api
            .get()
            .uri(path)
            .headers(h -> h.setBearerAuth(token))
            .retrieve()
            .body(JsonNode.class);
    }

    void publish(String pullPath, String token, String sha, List<Map<String, Object>> comments) {
        api.post()
            .uri(pullPath + "/reviews")
            .headers(h -> h.setBearerAuth(token))
            .body(
                Map.of(
                    "commit_id",
                    sha,
                    "event",
                    "COMMENT",
                    "comments",
                    comments,
                    "body",
                    "PRoff automated review · Verify suggestions before applying them."
                )
            )
            .retrieve()
            .toBodilessEntity();
    }
}
