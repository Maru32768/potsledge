package dev.marulabs.potsledge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.Surface;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class DocsConsistencyTest {
    private static final List<String> READMES = List.of("README.md", "README.ja.md");
    private static final List<String> ITEM_KEYS = List.of("item.potsledge.pot", "item.potsledge.sledgehammer");
    private static final List<String> QUOTED_UI_KEYS = List.of("screen.potsledge.demo",
                                                               "screen.potsledge.tuning",
                                                               "screen.potsledge.options_button",
                                                               "screen.potsledge.tuning.block_surfaces",
                                                               "key.potsledge.open_block_surfaces",
                                                               "screen.potsledge.param.stoneFriction",
                                                               "screen.potsledge.param.gripSpeed",
                                                               "screen.potsledge.param.potGrip",
                                                               "screen.potsledge.param.slimeBounce",
                                                               "screen.potsledge.param.headGrip",
                                                               "screen.potsledge.param.headSlip",
                                                               "screen.potsledge.param.mouseSensitivity",
                                                               "screen.potsledge.param.soundVolume");
    private static final Pattern ICE_ROW = Pattern.compile("^\\|\\s*`([^`]+)`\\s*\\|\\s*`([^`]+)`\\s*\\|\\s*`([^`]+)`\\s*\\|$");
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`\\r\\n]+`");
    private static final Pattern MD_LINK = Pattern.compile("!?\\[[^\\]]*\\]\\(((?:[^()\\s]+|\\([^()\\s]*\\))+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern REF_DEF = Pattern.compile("^\\[[^\\]]+\\]:\\s*<?([^>\\s]+)>?(?:\\s+.*)?$");
    private static final Pattern IMG_SRC = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]+)\"");
    private static final Pattern LINE_MARKER = Pattern.compile("^(#{1,6} |- )");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.+?)\\s*$");

    private static JsonObject lang(String name) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/potsledge/lang/" + name
                + ".json")))
                         .getAsJsonObject();
    }

    @Test
    void docsMatchVersionsInGradleProperties() throws IOException {
        var props = new Properties();
        try (var reader = new StringReader(Files.readString(Path.of("gradle.properties")))) {
            props.load(reader);
        }
        for (String readme : READMES) {
            String text = Files.readString(Path.of(readme));
            for (String key : List.of("minecraft_version", "loader_version", "fabric_api_version")) {
                String value = props.getProperty(key);
                assertNotNull(value, "Missing " + key + " in gradle.properties");
                assertTrue(text.contains("`" + value + "`"),
                           readme + " must mention `" + value + "` from gradle.properties (" + key + ")");
            }
        }
        String devDoc = Files.readString(Path.of("docs/development.md"));
        for (String key : List.of("minecraft_version", "loom_version")) {
            String value = props.getProperty(key);
            assertNotNull(value, "Missing " + key + " in gradle.properties");
            assertTrue(devDoc.contains("`" + value + "`"),
                       "docs/development.md must mention `" + value + "` from gradle.properties (" + key + ")");
        }
        String modVersion = props.getProperty("version");
        assertNotNull(modVersion, "Missing version in gradle.properties");
        String expectedJar = "`build/libs/potsledge-" + modVersion + ".jar`";
        assertTrue(devDoc.contains(expectedJar),
                   "docs/development.md must mention " + expectedJar + " from gradle.properties (version)");
    }

    @Test
    void readmesMatchInGameUiNamesFromTranslations() throws IOException {
        checkUiNames("README.md", "en_us", "**", "**", true);
        checkUiNames("README.ja.md", "ja_jp", "｢", "｣", false);
        String ja = Files.readString(Path.of("README.ja.md"));
        assertTrue(ja.contains("｢キー割り当て｣"), "README.ja.md must use Minecraft 1.21.1 Japanese screen title 'キー割り当て'");
        assertFalse(ja.contains("キー設定"), "README.ja.md must use 'キー割り当て' instead of 'キー設定'");
    }

    private static void checkUiNames(String readme,
                                     String language,
                                     String open,
                                     String close,
                                     boolean quoteItems) throws IOException {
        String text = Files.readString(Path.of(readme));
        var translations = lang(language);
        String langPath = "src/main/resources/assets/potsledge/lang/" + language + ".json";
        for (String key : QUOTED_UI_KEYS) {
            String expected = open + translations.get(key)
                                                 .getAsString()
                    + close;
            assertTrue(text.contains(expected),
                       readme + " is missing '" + expected + "' for " + key + " from " + langPath);
        }
        for (String key : ITEM_KEYS) {
            String value = translations.get(key)
                                       .getAsString();
            String expected = quoteItems ? open + value + close : value;
            assertTrue(text.contains(expected),
                       readme + " is missing '" + expected + "' for " + key + " from " + langPath);
        }
    }

    private static String formattedDefault(String key) {
        var spec = PhysicsTuningCatalog.SPECS.stream()
                                             .filter(s -> s.name()
                                                           .equals(key))
                                             .findFirst()
                                             .orElseThrow();
        return String.format(Locale.ROOT, spec.format(), PhysicsParams.DEFAULT.get(key));
    }

    @Test
    void docsMatchPhysicsAndDecorationDefaults() throws IOException {
        checkReadmeDefaults("README.md", "en_us", "**", "**");
        checkReadmeDefaults("README.ja.md", "ja_jp", "｢", "｣");
        String spec = Files.readString(Path.of("docs/physics-spec.md"));
        assertTrue(spec.contains("`" + Surface.SLIPPERY_VANILLA_FRICTION + "`"),
                   "docs/physics-spec.md must document Surface.SLIPPERY_VANILLA_FRICTION (`"
                           + Surface.SLIPPERY_VANILLA_FRICTION + "`)");
    }

    private static void checkReadmeDefaults(String readme,
                                            String language,
                                            String open,
                                            String close) throws IOException {
        var lines = Files.readAllLines(Path.of(readme));
        String text = String.join("\n", lines);
        var translations = lang(language);
        assertTrue(text.contains("`+" + PotDecoration.MAX_LEVEL + "`"),
                   readme + " must document PotDecoration.MAX_LEVEL (`+" + PotDecoration.MAX_LEVEL + "`)");
        assertTrue(text.contains("`" + Surface.SLIPPERY_VANILLA_FRICTION + "`"),
                   readme + " must document Surface.SLIPPERY_VANILLA_FRICTION (`" + Surface.SLIPPERY_VANILLA_FRICTION
                           + "`)");
        for (String param : List.of("stoneFriction", "gripSpeed", "potGrip", "slimeBounce")) {
            String label = open + translations.get("screen.potsledge.param." + param)
                                              .getAsString()
                    + close;
            String value = formattedDefault(param);
            var pair = Pattern.compile(Pattern.quote(label) + "[^\\r\\n]{0,20}`" + Pattern.quote(value) + "`");
            assertTrue(pair.matcher(text)
                           .find(),
                       readme + " must pair " + label + " with PhysicsParams.DEFAULT." + param + " (`" + value + "`)");
        }
        Map<String, Surface> documented = new HashMap<>();
        for (String line : lines) {
            var match = ICE_ROW.matcher(line.trim());
            if (match.matches() && match.group(1)
                                        .startsWith("minecraft:")) {
                documented.put(match.group(1),
                               new Surface(Double.parseDouble(match.group(2)), Double.parseDouble(match.group(3))));
            }
        }
        assertEquals(Surface.DEFAULTS,
                     documented,
                     readme + " built-in ice table must match Surface.DEFAULTS in Surface.java");
    }

    @Test
    void markdownLocalLinksAndAnchorsResolve() throws IOException {
        var docs = new ArrayList<Path>();
        docs.add(Path.of("README.md"));
        docs.add(Path.of("README.ja.md"));
        docs.add(Path.of("CHANGELOG.md"));
        docs.add(Path.of("CHANGELOG.ja.md"));
        docs.add(Path.of("AGENTS.md"));
        try (var walked = Files.walk(Path.of("docs"))) {
            walked.filter(p -> p.toString()
                                .endsWith(".md"))
                  .sorted()
                  .forEach(docs::add);
        }
        for (Path source : docs) {
            boolean fenced = false;
            for (String line : Files.readAllLines(source)) {
                if (line.trim()
                        .startsWith("```")) {
                    fenced = !fenced;
                    continue;
                }
                if (fenced) {
                    continue;
                }
                var ref = REF_DEF.matcher(line.trim());
                if (ref.matches()) {
                    verifyTarget(source, ref.group(1));
                    continue;
                }
                String stripped = INLINE_CODE.matcher(line)
                                             .replaceAll("");
                checkLinks(source, MD_LINK, stripped);
                checkLinks(source, IMG_SRC, stripped);
            }
        }
    }

    @Test
    void changelogsMatchLineForLine() throws IOException {
        List<String> english = Files.readAllLines(Path.of("CHANGELOG.md"));
        List<String> japanese = Files.readAllLines(Path.of("CHANGELOG.ja.md"));
        assertEquals(english.size(),
                     japanese.size(),
                     "CHANGELOG.md and CHANGELOG.ja.md must have the same number of lines");
        for (int i = 0; i < english.size(); i++) {
            String line = english.get(i);
            String where = "CHANGELOG.md and CHANGELOG.ja.md line " + (i + 1);
            if (line.startsWith("## [") || REF_DEF.matcher(line)
                                                  .matches()) {
                assertEquals(line, japanese.get(i), where + " must be identical");
            } else {
                assertEquals(shape(line), shape(japanese.get(i)), where + " must be the same kind of Markdown line");
            }
        }
    }

    private static String shape(String line) {
        var marker = LINE_MARKER.matcher(line);
        return marker.find() ? marker.group() : line.isBlank() ? "blank" : "text";
    }

    private static void checkLinks(Path source, Pattern pattern, String line) throws IOException {
        var matcher = pattern.matcher(line);
        while (matcher.find()) {
            verifyTarget(source, matcher.group(1));
        }
    }

    private static void verifyTarget(Path source, String raw) throws IOException {
        if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("mailto:")) {
            return;
        }
        int hash = raw.indexOf('#');
        String pathPart = hash >= 0 ? raw.substring(0, hash) : raw;
        String anchor = hash >= 0 ? URLDecoder.decode(raw.substring(hash + 1), StandardCharsets.UTF_8) : null;
        Path target = pathPart.isEmpty() ? source : (source.getParent() == null ? Path.of(pathPart) : source.getParent()
                                                                                                            .resolve(pathPart)).normalize();
        assertTrue(target.getRoot() == null && !target.startsWith(".."),
                   source + " must link to a relative path inside the repository: " + raw);
        assertTrue(Files.exists(target),
                   source + " links to missing file: " + raw + " (resolved: " + target
                           + "). Check the link and the testFiles includes in build.gradle.");
        if (anchor != null && !anchor.isEmpty()) {
            assertTrue(anchors(target).contains(anchor),
                       source + " links to missing heading anchor '#" + anchor + "' in " + target);
        }
    }

    private static Set<String> anchors(Path markdown) throws IOException {
        var result = new HashSet<String>();
        var counts = new HashMap<String, Integer>();
        boolean fenced = false;
        for (String line : Files.readAllLines(markdown)) {
            if (line.trim()
                    .startsWith("```")) {
                fenced = !fenced;
                continue;
            }
            if (fenced) {
                continue;
            }
            var match = HEADING.matcher(line);
            if (!match.matches()) {
                continue;
            }
            String slug = slugify(match.group(1));
            int seen = counts.merge(slug, 1, Integer::sum);
            result.add(seen == 1 ? slug : slug + "-" + (seen - 1));
        }
        return result;
    }

    private static String slugify(String heading) {
        var sb = new StringBuilder();
        String lower = heading.toLowerCase(Locale.ROOT)
                              .trim();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                sb.append(c);
            } else if (c == ' ') {
                sb.append('-');
            }
        }
        return sb.toString();
    }
}
