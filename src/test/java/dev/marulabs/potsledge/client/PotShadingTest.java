package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.PotDecoration.Material;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FastColor.ARGB32;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PotShadingTest {
    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static PotShading front(Material material, int level) {
        return new PotShading(new PotDecoration(material, level), new Vector3f(0, 0, 1), 0, 0);
    }

    @Test
    void bareIronIconHasAVisibleLipAndADarkOpening() {
        var icon = front(Material.NONE, 0);
        int lip = ARGB32.green(icon.color(0, 1, 0, 11));
        int belly = ARGB32.green(icon.color(0, 0, 1, 5));
        int inside = ARGB32.green(icon.color(0, 1, 0, 12));
        assertTrue(lip > belly + 50);
        assertTrue(belly > inside);
    }

    @Test
    void everyLevelOfGoldBrightensTheBelly() {
        int previous = 0;
        for (int i = 1; i <= 50; i++) {
            int color = front(Material.GOLD, i).color(0, 0, 1, 5);
            assertTrue(ARGB32.red(color) > ARGB32.red(previous));
            assertTrue(ARGB32.green(color) > ARGB32.green(previous));
            assertEquals(255, ARGB32.alpha(color));
            previous = color;
        }
        assertTrue(ARGB32.red(previous) > ARGB32.green(previous));
        assertTrue(ARGB32.green(previous) > ARGB32.blue(previous));
    }

    @Test
    void aGoldHighlightChangesWithTheViewAndIsBrighterThanYellowDye() {
        var side = new PotShading(new PotDecoration(Material.GOLD, 50), new Vector3f(1, 0, 0), 0, 0);
        int gold = front(Material.GOLD, 50).color(-.4f, .45f, .798f, 6);
        int yellow = front(Material.YELLOW, 50).color(-.4f, .45f, .798f, 6);
        int turned = side.color(-.4f, .45f, .798f, 6);
        assertTrue(ARGB32.blue(gold) > ARGB32.blue(yellow) + 100);
        assertTrue(ARGB32.blue(gold) > ARGB32.blue(turned) + 100);
    }

    @Test
    void adjacentOuterBandsShareTheSameColorAtTheirCommonEdge() {
        for (var material : Material.values()) {
            if (material == Material.NONE) {
                continue;
            }
            var shading = front(material, 50);
            assertEquals(shading.color(0, 0, 1, 4), shading.color(0, 0, 1, 5), material.name());
        }
    }

    @Test
    void gemstonesCatchTheSameBrightHighlightAsGoldAndKeepTheirOwnColorInShade() {
        var gold = front(Material.GOLD, 50);
        int highlight = gold.color(-.4f, .45f, .798f, 6);
        for (var gem : new Material[]{Material.DIAMOND, Material.EMERALD, Material.AMETHYST}) {
            var shading = front(gem, 50);
            assertEquals(highlight, shading.color(-.4f, .45f, .798f, 6), gem.name());
            assertNotEquals(gold.color(0, 0, 1, 5), shading.color(0, 0, 1, 5), gem.name());
        }
    }
}
