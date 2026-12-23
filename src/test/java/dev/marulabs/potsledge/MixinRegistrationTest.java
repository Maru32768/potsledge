package dev.marulabs.potsledge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.source.tree.ClassTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import org.junit.jupiter.api.Test;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MixinRegistrationTest {
    private static final String CONFIG = "potsledge.mixins.json";

    private static JsonObject resource(String name) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources", name)))
                         .getAsJsonObject();
    }

    @Test
    void fabricLoadsTheMixinConfigOnce() throws IOException {
        var configs = resource("fabric.mod.json").getAsJsonArray("mixins");
        int count = 0;
        for (var config : configs) {
            String name = config.isJsonObject() ? config.getAsJsonObject()
                                                        .get("config")
                                                        .getAsString()
                    : config.getAsString();
            if (CONFIG.equals(name)) {
                count++;
            }
        }
        assertEquals(1, count, CONFIG);
    }

    @Test
    void everyMixinIsRegisteredExactlyOnceOnItsOwnSide() throws IOException {
        var config = resource(CONFIG);
        var registered = new HashSet<String>();
        for (String side : new String[]{"mixins", "client", "server"}) {
            var names = new HashSet<String>();
            if (config.has(side)) {
                for (var entry : config.getAsJsonArray(side)) {
                    String name = config.get("package")
                                        .getAsString()
                            + "." + entry.getAsString();
                    assertTrue(registered.add(name), "Duplicate mixin: " + name);
                    names.add(name);
                }
            }
            var expected = switch (side) {
                case "mixins" -> mixinsIn("main");
                case "client" -> mixinsIn("client");
                default -> Set.<String>of();
            };
            assertEquals(expected, names, side);
        }
    }

    private static Set<String> mixinsIn(String sourceSet) throws IOException {
        var names = new HashSet<String>();
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = Files.walk(Path.of("src", sourceSet, "java"));
             var manager = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var sources = manager.getJavaFileObjectsFromPaths(files.filter(path -> path.toString()
                                                                                       .endsWith(".java"))
                                                                   .toList());
            var task = (JavacTask) compiler.getTask(null, manager, null, null, null, sources);
            for (var unit : task.parse()) {
                new TreeScanner<Void, String>() {
                    @Override
                    public Void visitClass(ClassTree tree, String prefix) {
                        String name = prefix + tree.getSimpleName();
                        for (var annotation : tree.getModifiers()
                                                  .getAnnotations()) {
                            String type = annotation.getAnnotationType()
                                                    .toString();
                            if (type.equals("Mixin") || type.equals("org.spongepowered.asm.mixin.Mixin")) {
                                assertTrue(names.add(name), name);
                            }
                        }
                        return super.visitClass(tree, name + "$");
                    }
                }.scan(unit, unit.getPackageName() + ".");
            }
        }
        return names;
    }
}
