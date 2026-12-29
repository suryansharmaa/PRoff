package com.proff.backend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.client.web.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
public class SecurityConfig {

    @Bean
    @Profile("github")
    ClientRegistrationRepository registrations(
        @Value("${GITHUB_CLIENT_ID}") String id,
        @Value("${GITHUB_CLIENT_SECRET}") String secret
    ) {
        var github = CommonOAuth2Provider.GITHUB.getBuilder("github")
            .clientId(id)
            .clientSecret(secret)
            .userNameAttributeName("id")
            .scope(java.util.Set.of())
            .build();
        return new InMemoryClientRegistrationRepository(github);
    }

    @Bean
    @Profile("github")
    OAuth2AuthorizedClientRepository clients() {
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, Environment env) throws Exception {
        http.requestCache(cache -> cache.disable());
        http.headers(h ->
            h.contentSecurityPolicy(c ->
                c.policyDirectives(
                    "default-src 'self'; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"
                )
            )
        );
        if (env.matchesProfiles("github")) {
            var allowed = GitHubUserIds.parseOptional(env.getProperty("GITHUB_USER_IDS"));
            http.csrf(c -> c.ignoringRequestMatchers("/api/webhooks/github"))
                .authorizeHttpRequests(a ->
                    a
                        .requestMatchers(
                            "/",
                            "/index.html",
                            "/favicon.svg",
                            "/assets/**",
                            "/api/session",
                            "/api/webhooks/github",
                            "/error"
                        )
                        .permitAll()
                        .anyRequest()
                        .access((auth, context) ->
                            new AuthorizationDecision(
                                auth.get() instanceof
                                    org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken &&
                                    (allowed.isEmpty() || allowed.contains(auth.get().getName()))
                            )
                        )
                )
                .oauth2Login(login -> login.defaultSuccessUrl("/#dashboard", true).failureUrl("/?login=failed#dashboard"))
                .logout(l -> l.logoutSuccessUrl("/"))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> res.setStatus(401)));
        } else {
            // Local single-user mode. JSON-only manual submissions remain usable from Postman.
            http.csrf(c -> c.ignoringRequestMatchers(request ->
                "/api/reviews".equals(request.getRequestURI()) &&
                request.getHeader("Origin") == null && request.getHeader("Sec-Fetch-Site") == null
            )).authorizeHttpRequests(a ->
                a.anyRequest().access((auth, ctx) -> {
                    var r = ctx.getRequest();
                    var loopback = java.util.Set.of("localhost", "127.0.0.1", "[::1]", "::1");
                    return new AuthorizationDecision(
                        loopback.contains(r.getServerName()) &&
                            (r.getRemoteAddr().equals("127.0.0.1") ||
                                r.getRemoteAddr().equals("::1") ||
                                r.getRemoteAddr().equals("0:0:0:0:0:0:0:1"))
                    );
                })
            );
        }
        return http.build();
    }
}
