package com.proff.backend;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

public final class GitHubUserIds {
    private static final Pattern NUMERIC_ID = Pattern.compile("[1-9][0-9]*");

    private GitHubUserIds() {
    }

    public static Set<String> parseOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return parse(raw);
    }

    public static Set<String> parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("GITHUB_USER_IDS must contain at least one numeric GitHub user ID.");
        }
        Set<String> ids = new LinkedHashSet<>();
        for (String entry : raw.split(",", -1)) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!NUMERIC_ID.matcher(trimmed).matches()) {
                throw new IllegalArgumentException("GITHUB_USER_IDS must contain only positive numeric GitHub user IDs.");
            }
            ids.add(trimmed);
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("GITHUB_USER_IDS must contain at least one numeric GitHub user ID.");
        }
        return Set.copyOf(ids);
    }
}
