package com.proff.backend;

import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
public class SessionController {

    private final Environment env;

    public SessionController(Environment env) {
        this.env = env;
    }

    @GetMapping("/api/session")
    public Map<String, Object> session(java.security.Principal principal, CsrfToken csrf) {
        boolean github = env.matchesProfiles("github");
        String login =
            principal instanceof OAuth2AuthenticationToken token
                ? token.getPrincipal().getAttribute("login")
                : "";
        boolean allowed = !github;
        if (github && principal != null) {
            var allowlist = GitHubUserIds.parseOptional(env.getProperty("GITHUB_USER_IDS"));
            allowed = allowlist.isEmpty() || allowlist.contains(principal.getName());
        }
        return Map.of(
            "allowed", allowed,
            "github",
            github,
            "login",
            github ? java.util.Objects.toString(login, "") : "Local developer",
            "csrf",
            csrf.getToken(),
            "slug",
            env.getProperty("proff.github.slug", "")
        );
    }
}
