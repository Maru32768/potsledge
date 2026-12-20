package dev.marulabs.gettingoverit.physics;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SurfaceTest {
    @Test void resolvesDefaultTableAndGlobalBlocks() {
        var ice = Surface.resolve("minecraft:ice", true, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), ice.surface());
        assertEquals(Surface.Source.DEFAULT_TABLE, ice.source());
        assertTrue(ice.hasTableEntry());

        var stone = Surface.resolve("minecraft:stone", false, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(new Surface(PhysicsParams.DEFAULT.stoneFriction(), PhysicsParams.DEFAULT.gripSpeed()), stone.surface());
        assertEquals(Surface.Source.GLOBAL_DEFAULT, stone.source());
        assertFalse(stone.hasTableEntry());
    }

    @Test void resolvesSlipperyModdedBlockFromMinecraftIceOrZeroFallback() {
        var modIce = Surface.resolve("create:slick_ice", true, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), modIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, modIce.source());

        var customIce = Map.of("minecraft:ice", new Surface(0.12, 3.5));
        var followsIce = Surface.resolve("create:slick_ice", true, PhysicsParams.DEFAULT, customIce);
        assertEquals(new Surface(0.12, 3.5), followsIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, followsIce.source());

        var withoutIce = Surface.resolve("create:slick_ice", true, PhysicsParams.DEFAULT, Map.of());
        assertEquals(new Surface(0, PhysicsParams.DEFAULT.gripSpeed()), withoutIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, withoutIce.source());
    }

    @Test void distinguishesCustomOverrideFromDefaultTable() {
        var custom = new HashMap<>(Surface.DEFAULTS);
        custom.put("minecraft:ice", new Surface(0.5, 4.0));
        custom.put("mymod:rubber", new Surface(1.8, 12.0));

        var editedIce = Surface.resolve("minecraft:ice", true, PhysicsParams.DEFAULT, custom);
        assertEquals(Surface.Source.CUSTOM, editedIce.source());
        assertFalse(Surface.isDefaultEntry("minecraft:ice", custom));

        var modRubber = Surface.resolve("mymod:rubber", false, PhysicsParams.DEFAULT, custom);
        assertEquals(new Surface(1.8, 12.0), modRubber.surface());
        assertEquals(Surface.Source.CUSTOM, modRubber.source());
        assertFalse(Surface.isDefaultEntry("mymod:rubber", custom));

        assertTrue(Surface.isDefaultEntry("minecraft:packed_ice", custom));
        assertTrue(Surface.isDefaultEntry("minecraft:stone", custom));
    }

    @Test void resolveSurfaceMatchesResolveForHotPath() {
        var table = new HashMap<>(Surface.DEFAULTS);
        table.put("mymod:grip_tile", new Surface(1.4, 9.0));
        var params = PhysicsParams.DEFAULT.with("stoneFriction", 0.65).with("gripSpeed", 5.5);
        var plain = Surface.plainFallback(params);
        var slippery = Surface.slipperyFallback(params, table);

        String[] ids = {"minecraft:stone", "minecraft:ice", "mymod:grip_tile", "mymod:mod_ice"};
        boolean[] slipFlags = {false, true, false, true};
        for (int i = 0; i < ids.length; i++) {
            assertEquals(
                    Surface.resolve(ids[i], slipFlags[i], params, table).surface(),
                    Surface.resolveSurface(ids[i], slipFlags[i], plain, slippery, table),
                    ids[i]);
        }
    }

    @Test void sanitizedClampsToPhysicsParamsRanges() {
        var clampedLow = new Surface(-5, -1).sanitized();
        assertEquals(PhysicsParams.min("stoneFriction"), clampedLow.friction());
        assertEquals(PhysicsParams.min("gripSpeed"), clampedLow.gripSpeed());

        var clampedHigh = new Surface(99, 999).sanitized();
        assertEquals(PhysicsParams.max("stoneFriction"), clampedHigh.friction());
        assertEquals(PhysicsParams.max("gripSpeed"), clampedHigh.gripSpeed());

        var nonFinite = new Surface(Double.NaN, Double.POSITIVE_INFINITY).sanitized();
        assertEquals(PhysicsParams.DEFAULT.stoneFriction(), nonFinite.friction());
        assertEquals(PhysicsParams.DEFAULT.gripSpeed(), nonFinite.gripSpeed());
    }
}
