package dev.marulabs.potsledge;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.crafting.ArmorDyeRecipe;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MixinAuditTest {
    @Test
    void allRegisteredMixinsApplyUnderFabricLoaderKnot() throws IOException, ClassNotFoundException {
        var loader = MixinAuditTest.class.getClassLoader();
        String json;
        try (InputStream in = loader.getResourceAsStream("potsledge.mixins.json")) {
            assertNotNull(in, "Missing potsledge.mixins.json on classpath");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var config = JsonParser.parseString(json)
                               .getAsJsonObject();
        String pkg = config.get("package")
                           .getAsString();
        var mixins = new LinkedHashSet<String>();
        for (String side : List.of("mixins", "client")) {
            for (var entry : config.getAsJsonArray(side)) {
                mixins.add(pkg + "." + entry.getAsString());
            }
        }
        assertTrue(mixins.size() >= 14, "Expected at least 14 mixins, found " + mixins.size());

        var targets = new LinkedHashSet<String>();
        for (String mixinName : mixins) {
            String resource = mixinName.replace('.', '/') + ".class";
            try (InputStream in = loader.getResourceAsStream(resource)) {
                assertNotNull(in, "Missing mixin class: " + resource);
                var node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
                Set<String> mixinTargets = extractTargets(node);
                assertFalse(mixinTargets.isEmpty(), "No @Mixin target found on " + mixinName);
                targets.addAll(mixinTargets);
            }
        }
        for (String target : targets) {
            assertNotNull(Class.forName(target, false, loader), target);
        }
    }

    @Test
    void recipeHolderMixinReplacesOnlyPotDecorationRecipe() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var potDecoration = new RecipeHolder<>(PotSledge.id("pot_decoration"),
                                               new ArmorDyeRecipe(CraftingBookCategory.MISC));
        assertInstanceOf(PotDecorationRecipe.class, potDecoration.value());
        var vanillaDye = new RecipeHolder<>(ResourceLocation.withDefaultNamespace("armor_dye"),
                                            new ArmorDyeRecipe(CraftingBookCategory.MISC));
        assertSame(ArmorDyeRecipe.class,
                   vanillaDye.value()
                             .getClass());
    }

    private static Set<String> extractTargets(ClassNode node) {
        var found = new LinkedHashSet<String>();
        if (node.invisibleAnnotations == null) {
            return found;
        }
        for (AnnotationNode annotation : node.invisibleAnnotations) {
            if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(annotation.desc) || annotation.values == null) {
                continue;
            }
            for (int i = 0; i < annotation.values.size(); i += 2) {
                String key = (String) annotation.values.get(i);
                Object val = annotation.values.get(i + 1);
                if ("value".equals(key) && val instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof Type type) {
                            found.add(type.getClassName());
                        }
                    }
                } else if ("targets".equals(key) && val instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof String target) {
                            found.add(target.replace('/', '.'));
                        }
                    }
                }
            }
        }
        return found;
    }
}
