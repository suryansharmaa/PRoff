package com.proff.backend.github;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("github")
@RequestMapping("/api/repositories")
class RepositoryController {

    private final Connections connections;
    private final GitHubClient github;
    private final OAuth2AuthorizedClientRepository clients;

    RepositoryController(
        Connections connections,
        GitHubClient github,
        OAuth2AuthorizedClientRepository clients
    ) {
        this.connections = connections;
        this.github = github;
        this.clients = clients;
    }

    record Settings(@jakarta.validation.constraints.NotNull Boolean enabled,
                    @jakarta.validation.constraints.NotNull Boolean publish) {}

    record Row(long id, String fullName, boolean enabled, boolean publish) {}

    private List<GitHubClient.Repo> accessible(OAuth2AuthenticationToken auth, HttpServletRequest request) {
        OAuth2AuthorizedClient client = clients.loadAuthorizedClient("github", auth, request);
        if (client == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED);
        try {
            return github.available(client.getAccessToken().getTokenValue(), auth.getName());
        } catch (org.springframework.web.client.HttpClientErrorException.Unauthorized ex) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED);
        } catch (org.springframework.web.client.RestClientException ex) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY);
        }
    }

    @GetMapping
    List<Row> list(OAuth2AuthenticationToken auth, HttpServletRequest request) {
        var saved = connections.findByOwnerId(auth.getName());
        return accessible(auth, request)
            .stream()
            .map(r -> {
                var found = saved
                    .stream()
                    .filter(
                        c ->
                            c.repoId == r.id() &&
                            c.installation == r.installation() &&
                            c.fullName.equals(r.fullName())
                    )
                    .findFirst();
                return new Row(
                    r.id(),
                    r.fullName(),
                    found.isPresent(),
                    found.map(c -> c.publish).orElse(false)
                );
            })
            .toList();
    }

    @PutMapping("/{id}")
    ResponseEntity<Void> update(
        @PathVariable long id,
        @jakarta.validation.Valid @RequestBody Settings settings,
        OAuth2AuthenticationToken auth,
        HttpServletRequest request
    ) {
        if (!settings.enabled() && settings.publish()) return ResponseEntity.badRequest().build();
        var repo = accessible(auth, request)
            .stream()
            .filter(r -> r.id() == id)
            .findFirst();
        if (repo.isEmpty()) return ResponseEntity.notFound().build();
        if (settings.enabled()) connections.save(
            new Connection(repo.get(), auth.getName(), settings.publish())
        );
        else connections.deleteById(id);
        return ResponseEntity.noContent().build();
    }
}
