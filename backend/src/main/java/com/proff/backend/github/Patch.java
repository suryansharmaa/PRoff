package com.proff.backend.github;

import com.proff.backend.review.dto.ReviewResponse;
import java.util.*;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

// Only newly added lines can be posted on GitHub's RIGHT side.
record Patch(String source, Map<Integer, Location> additions) {
    private static final Pattern HUNK = Pattern.compile(
        "^@@ -[0-9]+(?:,[0-9]+)? \\+([0-9]+)(?:,[0-9]+)? @@.*"
    );

    @Override
    public String toString() {
        return "Patch[redacted]";
    }

    record Location(String path, int line) {}

    static Patch parse(JsonNode files) {
        if (!files.isArray() || files.isEmpty()) throw new IllegalArgumentException();
        Map<Integer, Location> added = new HashMap<>();
        StringBuilder text = new StringBuilder();
        int index = 0;
        for (var file : files) {
            String name = file.path("filename").asString("");
            if (
                !name.matches("[^\\p{Cntrl}]+") || !file.path("patch").isString()
            ) throw new IllegalArgumentException();
            String patch = file.path("patch").stringValue().replace("\r\n", "\n");
            if (patch.contains("\r")) throw new IllegalArgumentException();
            text.append("+++ ").append(name).append('\n');
            index++;
            int right = -1;
            int count = 0;
            for (String line : patch.split("\n")) {
                var header = HUNK.matcher(line);
                text.append(line).append('\n');
                if (text.length() > 10000) throw new IllegalArgumentException();
                index++;
                if (header.matches()) right = Integer.parseInt(header.group(1));
                else if (right < 0) throw new IllegalArgumentException();
                else if (line.startsWith("+")) {
                    if (right < 1) throw new IllegalArgumentException();
                    added.put(index, new Location(name, right++));
                    count++;
                } else if (line.startsWith(" ")) right++;
                else if (
                    !line.startsWith("-") && !line.startsWith("\\")
                ) throw new IllegalArgumentException();
            }
            if (count != file.path("additions").asInt(-1)) throw new IllegalArgumentException();
        }
        return new Patch(text.toString(), added);
    }

    List<Map<String, Object>> comments(ReviewResponse response) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (var finding : response.findings()) {
            if (finding.lineNumber() == null) continue;
            Location location = additions.get(finding.lineNumber());
            if (location == null) continue;
            String text =
                finding.title() + "\n" + finding.explanation() + "\nSuggested fix: " + finding.suggestedFix();
            // Indented code prevents generated Markdown from loading images or pinging users.
            String body =
                "**PRoff · " +
                finding.severity() +
                " · " +
                finding.category() +
                "**\n\n    " +
                text.replace("\r", "").replace("\n", "\n    ");
            if (body.length() <= 5000) result.add(
                Map.of("path", location.path(), "line", location.line(), "side", "RIGHT", "body", body)
            );
            if (result.size() == 10) break;
        }
        return result;
    }
}
