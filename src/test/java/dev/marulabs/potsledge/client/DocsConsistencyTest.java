package dev.marulabs.potsledge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.potsledge.PotFinish;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.Surface;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private static final List<String> REQUIRED_UI_KEYS = List.of("item.potsledge.pot",
                                                                 "item.potsledge.sledgehammer",
                                                                 "screen.potsledge.tuning",
                                                                 "screen.potsledge.options_button",
                                                                 "screen.potsledge.tuning.block_surfaces",
                                                                 "key.potsledge.open_block_surfaces",
                                                                 "screen.potsledge.param.stoneFriction",
                                                                 "screen.potsledge.param.gripSpeed",
                                                                 "screen.potsledge.param.potGrip",
                                                                 "screen.potsledge.param.headGrip",
                                                                 "screen.potsledge.param.headSlip",
                                                                 "screen.potsledge.param.mouseSensitivity",
                                                                 "screen.potsledge.param.soundVolume");
    private static final Pattern ICE_ROW = Pattern.compile("^\\|\\s*`([^`]+)`\\s*\\|\\s*`([^`]+)`\\s*\\|\\s*`([^`]+)`\\s*\\|$");
    private static final Pattern MD_LINK = Pattern.compile("!?\\[[^\\]]*\\]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern IMG_SRC = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]+)\"");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.+?)\\s*$");

    private static JsonObject lang(String name) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/potsledge/lang/" + name
                + ".json")))
                         .getAsJsonObject();
    }

    @Test
    void readmesMatchVersionsInGradleProperties() throws IOException {
        var props = new Properties();
        try (var reader = new StringReader(Files.readString(Path.of("gradle.properties")))) {
            props.load(reader);
        }
        for (String readme : List.of("README.md", "README.ja.md")) {
            String text = Files.readString(Path.of(readme));
            for (String key : List.of("minecraft_version", "loader_version", "fabric_api_version")) {
                String value = props.getProperty(key);
                assertNotNull(value, "Missing " + key + " in gradle.properties");
                assertTrue(text.contains("`" + value + "`"),
                           readme + " must mention `" + value + "` from gradle.properties (" + key + ")");
            }
        }
    }

    @Test
    void readmesMatchInGameUiNamesFromTranslations() throws IOException {
        checkUiNames("README.md", "en_us", true);
        checkUiNames("README.ja.md", "ja_jp", false);
        String ja = Files.readString(Path.of("README.ja.md"));
        assertTrue(ja.contains("キー割り当て"), "README.ja.md must use Minecraft 1.21.1 Japanese screen title 'キー割り当て'");
        assertFalse(ja.contains("キー設定"), "README.ja.md must use 'キー割り当て' instead of 'キー設定'");
    }

    private static void checkUiNames(String readme, String language, boolean checkBoldPotItem) throws IOException {
        String text = Files.readString(Path.of(readme));
        var translations = lang(language);
        String langPath = "src/main/resources/assets/potsledge/lang/" + language + ".json";
        for (String key : REQUIRED_UI_KEYS) {
            String value = translations.get(key)
                                       .getAsString();
            assertTrue(text.contains(value), readme + " is missing '" + value + "' for " + key + " from " + langPath);
        }
        if (checkBoldPotItem) {
            String potName = translations.get("item.potsledge.pot")
                                         .getAsString();
            assertTrue(text.contains("**" + potName + "**"),
                       readme + " must refer to the in-game pot item as **" + potName + "** (from " + langPath + ")");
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
    void readmesMatchPhysicsAndFinishDefaults() throws IOException {
        String stoneFriction = formattedDefault("stoneFriction");
        String gripSpeed = formattedDefault("gripSpeed");
        String potGrip = formattedDefault("potGrip");
        for (String readme : List.of("README.md", "README.ja.md")) {
            var lines = Files.readAllLines(Path.of(readme));
            String text = String.join("\n", lines);
            assertTrue(text.contains("`" + PotFinish.MAX_COATS + "`"),
                       readme + " must document PotFinish.MAX_COATS (`" + PotFinish.MAX_COATS + "`)");
            assertTrue(text.contains("`" + Surface.SLIPPERY_VANILLA_FRICTION + "`"),
                       readme + " must document Surface.SLIPPERY_VANILLA_FRICTION (`"
                               + Surface.SLIPPERY_VANILLA_FRICTION + "`)");
            assertTrue(text.contains("`" + stoneFriction + "`"),
                       readme + " must document PhysicsParams.DEFAULT.stoneFriction (`" + stoneFriction + "`)");
            assertTrue(text.contains("`" + gripSpeed + "`"),
                       readme + " must document PhysicsParams.DEFAULT.gripSpeed (`" + gripSpeed + "`)");
            assertTrue(text.contains("`" + potGrip + "`"),
                       readme + " must document PhysicsParams.DEFAULT.potGrip (`" + potGrip + "`)");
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
    }

    @Test
    void markdownLocalLinksAndAnchorsResolve() throws IOException {
        for (String doc : List.of("README.md", "README.ja.md", "docs/development.md", "docs/physics-spec.md")) {
            Path source = Path.of(doc);
            String text = Files.readString(source);
            checkLinks(source, MD_LINK, text);
            checkLinks(source, IMG_SRC, text);
        }
    }

    private static void checkLinks(Path source, Pattern pattern, String text) throws IOException {
        var matcher = pattern.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group(1);
            if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("mailto:")) {
                continue;
            }
            int hash = raw.indexOf('#');
            String pathPart = hash >= 0 ? raw.substring(0, hash) : raw;
            String anchor = hash >= 0 ? raw.substring(hash + 1) : null;
            Path target = pathPart.isEmpty() ? source
                    : (source.getParent() == null ? Path.of(pathPart) : source.getParent()
                                                                              .resolve(pathPart)).normalize();
            assertTrue(Files.exists(target), source + " links to missing file: " + raw + " (resolved: " + target + ")");
            if (anchor != null && !anchor.isEmpty()) {
                assertTrue(anchors(target).contains(anchor),
                           source + " links to missing heading anchor '#" + anchor + "' in " + target);
            }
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
