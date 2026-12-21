package dev.marulabs.gettingoverit.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.Surface;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PhysicsConfigStoreTest {
    @AfterEach void restoreStore() {
        PhysicsConfigStore.update(PhysicsParams.DEFAULT);
        PhysicsConfigStore.resetSurfaces();
    }

    @Test void roundTripsModdedAndVanillaBlockSurfacesThroughJson() {
        var table = new TreeMap<>(Surface.DEFAULTS);
        table.put("create:brass_block", new Surface(1.35, 9.5));
        table.put("minecraft:stone", new Surface(0.25, 3.0));

        String json = PhysicsConfigStore.toJson(PhysicsParams.DEFAULT, table);
        var parsed = PhysicsConfigStore.parseJson(json);

        assertEquals(PhysicsParams.DEFAULT, parsed.params());
        assertEquals(table, parsed.surfaces());
    }

    @Test void parseJsonHandlesPartialRowsInvalidRowsAndMissingTable() {
        var missingTable = PhysicsConfigStore.parseJson("{\"schemaVersion\":8,\"stoneFriction\":0.6,\"gripSpeed\":5.0}");
        assertEquals(Surface.DEFAULTS, missingTable.surfaces());

        String partial = """
                {
                  "schemaVersion": 8,
                  "stoneFriction": 0.6,
                  "gripSpeed": 5.0,
                  "blockSurfaces": {
                    "mymod:only_friction": { "friction": 0.15 },
                    "mymod:only_grip": { "gripSpeed": 12.0 },
                    "mymod:clamped": { "friction": 99.0, "gripSpeed": -4.0 },
                    "mymod:bad_row": "ignored"
                  }
                }
                """;
        var parsed = PhysicsConfigStore.parseJson(partial);
        assertEquals(new Surface(0.15, 5.0), parsed.surfaces().get("mymod:only_friction"));
        assertEquals(new Surface(0.6, 12.0), parsed.surfaces().get("mymod:only_grip"));
        assertEquals(new Surface(PhysicsParams.max("stoneFriction"), PhysicsParams.min("gripSpeed")),
                parsed.surfaces().get("mymod:clamped"));
        assertFalse(parsed.surfaces().containsKey("mymod:bad_row"));
    }

    @Test void aFileFromBeforeThePotGripResetsTheTerrainFrictionAndGripSpeed() {
        var parsed = PhysicsConfigStore.parseJson("{\"schemaVersion\":7,\"stoneFriction\":0.8,\"gripSpeed\":5.0}");
        assertEquals(PhysicsParams.DEFAULT.stoneFriction(), parsed.params().stoneFriction());
        assertEquals(PhysicsParams.DEFAULT.potGrip(), parsed.params().potGrip());
        assertEquals(PhysicsParams.DEFAULT.gripSpeed(), parsed.params().gripSpeed());
    }

    @Test void anOldFileTakesTheNewIceOnlyWhereItHeldTheOldDefault() {
        String rows = """
                "blockSurfaces": {
                  "minecraft:ice": { "friction": 0.03, "gripSpeed": 2.0 },
                  "minecraft:packed_ice": { "friction": 0.02, "gripSpeed": 1.0 },
                  "minecraft:glass": { "friction": 0.03, "gripSpeed": 2.0 }
                }}""";
        var old = PhysicsConfigStore.parseJson("{\"schemaVersion\":8," + rows).surfaces();
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), old.get("minecraft:ice"));
        assertEquals(new Surface(0.02, 1), old.get("minecraft:packed_ice"));
        assertEquals(new Surface(0.03, 2), old.get("minecraft:glass"));

        var current = PhysicsConfigStore.parseJson("{\"schemaVersion\":9," + rows).surfaces();
        assertEquals(new Surface(0.03, 2), current.get("minecraft:ice"));
    }

    @Test void mutatingAndResettingSurfacesPreservesOtherEntries() {
        PhysicsConfigStore.resetSurfaces();

        PhysicsConfigStore.updateSurface("mymod:rubber", new Surface(1.6, 10.0));
        PhysicsConfigStore.updateSurface("minecraft:ice", new Surface(0.5, 4.0));
        assertEquals(new Surface(1.6, 10.0), PhysicsConfigStore.surfaces().get("mymod:rubber"));
        assertEquals(new Surface(0.5, 4.0), PhysicsConfigStore.surfaces().get("minecraft:ice"));

        // Resetting a non-default block removes its override; resetting ice restores its default row.
        PhysicsConfigStore.resetSurface("mymod:rubber");
        assertFalse(PhysicsConfigStore.surfaces().containsKey("mymod:rubber"));
        assertEquals(new Surface(0.5, 4.0), PhysicsConfigStore.surfaces().get("minecraft:ice"));

        PhysicsConfigStore.resetSurface("minecraft:ice");
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), PhysicsConfigStore.surfaces().get("minecraft:ice"));

        PhysicsConfigStore.updateSurface("mymod:slime_brick", new Surface(0.05, 1.5));
        PhysicsConfigStore.resetSurfaces();
        assertEquals(Surface.DEFAULTS, PhysicsConfigStore.surfaces());
    }
}
