package dev.marulabs.potsledge.physics;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceTest {
    private static final Surface STONE = new Surface(.15, 6);

    @Test
    void resolvesDefaultTableAndMaterialBlocks() {
        var ice = Surface.resolve("minecraft:ice", true, STONE, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), ice.surface());
        assertEquals(Surface.Source.DEFAULT_TABLE, ice.source());
        assertTrue(ice.hasTableEntry());

        var stone = Surface.resolve("minecraft:stone", false, STONE, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(STONE, stone.surface());
        assertEquals(Surface.Source.MATERIAL_DEFAULT, stone.source());
        assertFalse(stone.hasTableEntry());
    }

    @Test
    void resolvesSlipperyModdedBlockFromMinecraftIceOrZeroFallback() {
        var modIce = Surface.resolve("create:slick_ice", true, STONE, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), modIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, modIce.source());

        var customIce = Map.of("minecraft:ice", new Surface(0.12, 3.5));
        var followsIce = Surface.resolve("create:slick_ice", true, STONE, PhysicsParams.DEFAULT, customIce);
        assertEquals(new Surface(0.12, 3.5), followsIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, followsIce.source());

        var withoutIce = Surface.resolve("create:slick_ice", true, STONE, PhysicsParams.DEFAULT, Map.of());
        assertEquals(new Surface(0, PhysicsParams.DEFAULT.gripSpeed()), withoutIce.surface());
        assertEquals(Surface.Source.SLIPPERY_FALLBACK, withoutIce.source());
    }

    @Test
    void distinguishesCustomOverrideFromDefaultTable() {
        var custom = new HashMap<>(Surface.DEFAULTS);
        custom.put("minecraft:ice", new Surface(0.5, 4.0));
        custom.put("mymod:rubber", new Surface(1.8, 12.0));

        var editedIce = Surface.resolve("minecraft:ice", true, STONE, PhysicsParams.DEFAULT, custom);
        assertEquals(Surface.Source.CUSTOM, editedIce.source());
        assertFalse(Surface.isDefaultEntry("minecraft:ice", custom));

        var modRubber = Surface.resolve("mymod:rubber", false, STONE, PhysicsParams.DEFAULT, custom);
        assertEquals(new Surface(1.8, 12.0), modRubber.surface());
        assertEquals(Surface.Source.CUSTOM, modRubber.source());
        assertFalse(Surface.isDefaultEntry("mymod:rubber", custom));

        assertTrue(Surface.isDefaultEntry("minecraft:packed_ice", custom));
        assertTrue(Surface.isDefaultEntry("minecraft:stone", custom));
    }

    @Test
    void resolveSurfaceMatchesResolveForHotPath() {
        var table = new HashMap<>(Surface.DEFAULTS);
        table.put("mymod:grip_tile", new Surface(1.4, 9.0));
        var params = PhysicsParams.DEFAULT.with("stoneFriction", 0.65)
                                          .with("gripSpeed", 5.5);
        var plain = STONE.scaled(params);
        var slippery = Surface.slipperyFallback(params, table);

        String[] ids = {"minecraft:stone", "minecraft:ice", "mymod:grip_tile", "mymod:mod_ice"};
        boolean[] slipFlags = {false, true, false, true};
        for (int i = 0; i < ids.length; i++) {
            assertEquals(Surface.resolve(ids[i], slipFlags[i], STONE, params, table)
                                .surface(),
                         Surface.resolveSurface(ids[i], slipFlags[i], plain, slippery, table),
                         ids[i]);
        }
    }

    @Test
    void aMaterialFollowsTheGlobalSlidersWithinTheirRanges() {
        var params = PhysicsParams.DEFAULT;
        var doubled = params.with("stoneFriction", params.stoneFriction() * 2)
                            .with("gripSpeed", params.gripSpeed() * 2);
        assertEquals(new Surface(.3, 12), STONE.scaled(doubled));
        assertEquals(new Surface(.6, 5),
                     Surface.BASE.scaled(params.with("stoneFriction", .6)
                                               .with("gripSpeed", 5)));

        var sticky = new Surface(.4, 12);
        assertEquals(new Surface(2, 40),
                     sticky.scaled(params.with("stoneFriction", 2)
                                         .with("gripSpeed", 40)));
        assertEquals(new Surface(0, .5),
                     STONE.scaled(params.with("stoneFriction", 0)
                                        .with("gripSpeed", .5)));
    }

    @Test
    void sanitizedClampsToPhysicsParamsRanges() {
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
