package dev.marulabs.release;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseNotesTest {
    private static final String ENGLISH = "# Changelog\r\n\r\n## [Unreleased]\r\n\r\n## [1.1.0] - 2027-01-05\r\n\r\n### Added\r\n\r\n- Second.\r\n\r\n"
            + "## [1.0.0] - 2026-12-28\r\n\r\n### Added\r\n\r\n- First.\r\n\r\n[1.0.0]: https://example.com\r\n";
    private static final String JAPANESE = "# 変更履歴\n\n## [Unreleased]\n\n## [1.1.0] - 2027-01-05\n\n### 追加\n\n- 2つ目。\n\n"
            + "## [1.0.0] - 2026-12-28\n\n### 追加\n\n- 最初。\n\n[1.0.0]: https://example.com\n";

    @Test
    void putsTheEnglishSectionBeforeTheJapaneseOne() {
        assertEquals("### Added\n\n- Second.\n\n---\n\n## 日本語\n\n### 追加\n\n- 2つ目。",
                     ReleaseNotes.body(ENGLISH, JAPANESE, "1.1.0"));
    }

    @Test
    void dropsLinkDefinitionsAfterTheLastSection() {
        assertEquals("### Added\n\n- First.", ReleaseNotes.section(ENGLISH, "1.0.0", "CHANGELOG.md"));
    }

    @Test
    void rejectsMissingUndatedAndEmptySections() {
        assertMessage("has no section for 1.1", () -> ReleaseNotes.section(ENGLISH, "1.1", "CHANGELOG.md"));
        assertMessage("has no section for 2.0.0", () -> ReleaseNotes.body(ENGLISH, JAPANESE, "2.0.0"));
        assertMessage("Date the CHANGELOG.ja.md section",
                      () -> ReleaseNotes.body(ENGLISH, JAPANESE.replace("[1.1.0] - 2027-01-05", "[1.1.0]"), "1.1.0"));
        assertMessage("CHANGELOG.md has no release notes",
                      () -> ReleaseNotes.section("## [1.0.0] - 2026-12-28\n\n[1.0.0]:https://example.com\n",
                                                 "1.0.0",
                                                 "CHANGELOG.md"));
        assertMessage("CHANGELOG.ja.md has no release notes",
                      () -> ReleaseNotes.body(ENGLISH, JAPANESE.replace("- 2つ目。\n\n", ""), "1.1.0"));
    }

    private static void assertMessage(String expected, Runnable action) {
        String message = assertThrows(IllegalArgumentException.class, action::run).getMessage();
        assertTrue(message.contains(expected), message);
    }
}
