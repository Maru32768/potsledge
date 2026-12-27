package dev.marulabs.release;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ReleaseNotes {
    private static final Pattern LINK_DEFINITION = Pattern.compile("^\\[[^\\]]+\\]: ");

    private ReleaseNotes() {
    }

    public static String body(String english, String japanese, String version) {
        return section(english, version, "CHANGELOG.md") + "\n\n---\n\n## 日本語\n\n"
                + section(japanese, version, "CHANGELOG.ja.md");
    }

    static String section(String changelog, String version, String file) {
        List<String> lines = changelog.lines()
                                      .toList();
        String heading = "## [" + version + "]";
        int start = 0;
        while (start < lines.size() && !lines.get(start)
                                             .startsWith(heading)) {
            start++;
        }
        if (start == lines.size()) {
            throw new IllegalArgumentException(file + " has no section for " + version);
        }
        if (!lines.get(start)
                  .matches(Pattern.quote(heading) + " - \\d{4}-\\d{2}-\\d{2}")) {
            throw new IllegalArgumentException("Date the " + file + " section for " + version + " before releasing");
        }
        int end = start + 1;
        while (end < lines.size() && !lines.get(end)
                                           .startsWith("## [")) {
            end++;
        }
        String body = lines.subList(start + 1, end)
                           .stream()
                           .filter(line -> !LINK_DEFINITION.matcher(line)
                                                           .find())
                           .collect(Collectors.joining("\n"))
                           .strip();
        if (body.lines()
                .noneMatch(line -> !line.isBlank() && !line.startsWith("#"))) {
            throw new IllegalArgumentException(file + " has no release notes for " + version);
        }
        return body;
    }
}
