package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Entry;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Filter;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Layout;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Rect;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.SurfaceField;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.Surface;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlockSurfaceCatalogTest {
    private static final List<Entry> SAMPLE = List.of(new Entry("minecraft:stone",
                                                                "minecraft",
                                                                "Minecraft",
                                                                "石",
                                                                false,
                                                                true,
                                                                false),
                                                      new Entry("minecraft:ice",
                                                                "minecraft",
                                                                "Minecraft",
                                                                "氷",
                                                                true,
                                                                false,
                                                                false),
                                                      new Entry("minecraft:packed_ice",
                                                                "minecraft",
                                                                "Minecraft",
                                                                "氷塊",
                                                                true,
                                                                false,
                                                                false),
                                                      new Entry("create:brass_block",
                                                                "create",
                                                                "Create",
                                                                "真鍮ブロック",
                                                                false,
                                                                true,
                                                                false),
                                                      new Entry("ae2:sky_stone_block",
                                                                "ae2",
                                                                "Applied Energistics 2",
                                                                "スカイストーンブロック",
                                                                false,
                                                                false,
                                                                false),
                                                      new Entry("create:slick_ice",
                                                                "create",
                                                                "Create",
                                                                "滑る氷",
                                                                true,
                                                                false,
                                                                false),
                                                      new Entry("oldmod:missing_tile",
                                                                "oldmod",
                                                                "",
                                                                "oldmod:missing_tile",
                                                                false,
                                                                false,
                                                                true));

    private static final List<Entry> REGISTRY = SAMPLE.stream()
                                                      .filter(entry -> !entry.missing())
                                                      .toList();

    private static String modName(String namespace) {
        return "mod of " + namespace;
    }

    @Test
    void filtersByModeAndSupportsModdedAndNearbyBlocks() {
        var surfaces = new HashMap<>(Surface.DEFAULTS);
        surfaces.put("oldmod:missing_tile", new Surface(1.2, 6.0));

        assertEquals(SAMPLE.size(),
                     BlockSurfaceCatalog.filter(SAMPLE, Filter.ALL, "", surfaces)
                                        .size());

        var configured = BlockSurfaceCatalog.filter(SAMPLE, Filter.CONFIGURED, "", surfaces);
        assertEquals(List.of("minecraft:ice", "minecraft:packed_ice", "oldmod:missing_tile"),
                     configured.stream()
                               .map(Entry::id)
                               .toList());

        var modded = BlockSurfaceCatalog.filter(SAMPLE, Filter.MODDED, "", surfaces);
        assertEquals(List.of("create:brass_block", "ae2:sky_stone_block", "create:slick_ice", "oldmod:missing_tile"),
                     modded.stream()
                           .map(Entry::id)
                           .toList());

        var nearby = BlockSurfaceCatalog.filter(SAMPLE, Filter.NEARBY, "", surfaces);
        assertEquals(List.of("minecraft:stone", "create:brass_block"),
                     nearby.stream()
                           .map(Entry::id)
                           .toList());
    }

    @Test
    void configuredFilterStillShowsDeletedDefaultTableEntry() {
        Map<String, Surface> withoutIce = Map.of("minecraft:packed_ice", Surface.DEFAULTS.get("minecraft:packed_ice"));
        var configured = BlockSurfaceCatalog.filter(SAMPLE, Filter.CONFIGURED, "", withoutIce);
        assertTrue(configured.stream()
                             .anyMatch(e -> e.id()
                                             .equals("minecraft:ice")));
    }

    @Test
    void searchesByIdNamespaceDisplayNameAndFullWidthSpaceTokens() {
        var byNamespace = BlockSurfaceCatalog.filter(SAMPLE, Filter.ALL, "create:", Surface.DEFAULTS);
        assertEquals(List.of("create:brass_block", "create:slick_ice"),
                     byNamespace.stream()
                                .map(Entry::id)
                                .toList());

        var byJapanese = BlockSurfaceCatalog.filter(SAMPLE, Filter.ALL, "氷", Surface.DEFAULTS);
        assertEquals(List.of("minecraft:ice", "minecraft:packed_ice", "create:slick_ice"),
                     byJapanese.stream()
                               .map(Entry::id)
                               .toList());

        var multiToken = BlockSurfaceCatalog.filter(SAMPLE, Filter.ALL, "CREATE\u3000氷", Surface.DEFAULTS);
        assertEquals(List.of("create:slick_ice"),
                     multiToken.stream()
                               .map(Entry::id)
                               .toList());

        var byModDisplayName = BlockSurfaceCatalog.filter(SAMPLE, Filter.ALL, "Applied Energistics", Surface.DEFAULTS);
        assertEquals(List.of("ae2:sky_stone_block"),
                     byModDisplayName.stream()
                                     .map(Entry::id)
                                     .toList());
    }

    @Test
    void stepsFrictionAndGripByExactSingleIncrementsWithinBounds() {
        assertEquals(0.805, SurfaceField.FRICTION.step(0.8, 1), 1e-9);
        assertEquals(0.795, SurfaceField.FRICTION.step(0.8, -1), 1e-9);
        assertEquals(0.0, SurfaceField.FRICTION.step(0.0, -1), 1e-9);
        assertEquals(2.0, SurfaceField.FRICTION.step(2.0, 1), 1e-9);

        assertEquals(4.5, SurfaceField.GRIP_SPEED.step(4.0, 1), 1e-9);
        assertEquals(3.5, SurfaceField.GRIP_SPEED.step(4.0, -1), 1e-9);
        assertEquals(0.5, SurfaceField.GRIP_SPEED.step(0.5, -1), 1e-9);
        assertEquals(40.0, SurfaceField.GRIP_SPEED.step(40.0, 1), 1e-9);
    }

    @Test
    void formatsSnapsAndParsesNumbersAccurately() {
        assertEquals(0.015, SurfaceField.FRICTION.snap(0.0149), 1e-9);
        assertEquals(0.0, SurfaceField.FRICTION.snap(-1.0), 1e-9);
        assertEquals(2.0, SurfaceField.FRICTION.snap(5.0), 1e-9);
        assertEquals(0.5, SurfaceField.GRIP_SPEED.snap(0.1), 1e-9);
        assertEquals(40.0, SurfaceField.GRIP_SPEED.snap(99.0), 1e-9);

        assertEquals("0.015", SurfaceField.FRICTION.format(0.015));
        assertEquals("0.03", SurfaceField.FRICTION.format(0.03));
        assertEquals("0.80", SurfaceField.FRICTION.format(0.8));
        assertEquals("0.00", SurfaceField.FRICTION.format(0.0));
        assertEquals("2.0", SurfaceField.GRIP_SPEED.format(2.0));
        assertEquals("0.5", SurfaceField.GRIP_SPEED.format(0.5));

        assertEquals(0.015,
                     BlockSurfaceCatalog.parseNumber("０．０１５")
                                        .orElseThrow(),
                     1e-9);
        assertEquals(1.25,
                     BlockSurfaceCatalog.parseNumber("  1.25 ")
                                        .orElseThrow(),
                     1e-9);
        assertTrue(BlockSurfaceCatalog.parseNumber("")
                                      .isEmpty());
        assertTrue(BlockSurfaceCatalog.parseNumber("abc")
                                      .isEmpty());
        assertTrue(BlockSurfaceCatalog.parseNumber("NaN")
                                      .isEmpty());
    }

    @Test
    void surfaceFieldsReadAndReplaceTheirOwnNumber() {
        var surface = new Surface(0.25, 6.0);
        assertEquals(0.25, SurfaceField.FRICTION.get(surface));
        assertEquals(6.0, SurfaceField.GRIP_SPEED.get(surface));
        assertEquals(new Surface(1.5, 6.0), SurfaceField.FRICTION.with(surface, 1.5));
        assertEquals(new Surface(0.25, 9.0), SurfaceField.GRIP_SPEED.with(surface, 9.0));

        assertEquals(PhysicsParams.min("stoneFriction"), SurfaceField.FRICTION.min());
        assertEquals(PhysicsParams.max("stoneFriction"), SurfaceField.FRICTION.max());
        assertEquals(PhysicsParams.min("gripSpeed"), SurfaceField.GRIP_SPEED.min());
        assertEquals(PhysicsParams.max("gripSpeed"), SurfaceField.GRIP_SPEED.max());
    }

    @Test
    void presetsForIceTakeTheirValuesFromTheDefaultTable() {
        var byKey = new HashMap<String, Surface>();
        for (var preset : BlockSurfaceCatalog.PRESETS) {
            byKey.put(preset.key(), new Surface(preset.friction(), preset.gripSpeed()));
        }
        assertEquals(Surface.DEFAULTS.get("minecraft:blue_ice"), byKey.get("block_surfaces.preset.blue_ice"));
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), byKey.get("block_surfaces.preset.ice"));
        assertEquals(new Surface(0.15, 6.0), byKey.get("block_surfaces.preset.stone"));
        assertEquals(new Surface(1.5, 8.0), byKey.get("block_surfaces.preset.high_friction"));
    }

    @Test
    void reconcileAddsARowForEachConfiguredBlockTheRegistryLacks() {
        var surfaces = new HashMap<String, Surface>();
        surfaces.put("minecraft:ice", new Surface(0.005, 2.0));
        surfaces.put("oldmod:missing_tile", new Surface(1.2, 6.0));
        surfaces.put("gone:slab", new Surface(0.4, 3.0));

        var entries = BlockSurfaceCatalog.reconcileEntries(REGISTRY, surfaces, BlockSurfaceCatalogTest::modName);

        assertEquals(REGISTRY, entries.subList(0, REGISTRY.size()));
        assertEquals(List.of(new Entry("gone:slab", "gone", "mod of gone", "gone:slab", false, false, true),
                             new Entry("oldmod:missing_tile",
                                       "oldmod",
                                       "mod of oldmod",
                                       "oldmod:missing_tile",
                                       false,
                                       false,
                                       true)),
                     entries.subList(REGISTRY.size(), entries.size()));
    }

    @Test
    void reconcileDoesNotRepeatABlockOfTheRegistry() {
        Map<String, Surface> surfaces = Map.of("minecraft:ice",
                                               new Surface(0.005, 2.0),
                                               "create:brass_block",
                                               new Surface(0.4, 3.0));
        assertEquals(REGISTRY,
                     BlockSurfaceCatalog.reconcileEntries(REGISTRY, surfaces, BlockSurfaceCatalogTest::modName));
        assertEquals(REGISTRY,
                     BlockSurfaceCatalog.reconcileEntries(REGISTRY, Map.of(), BlockSurfaceCatalogTest::modName));
    }

    @Test
    void reconcileFollowsTheSurfacesThroughAResetAndItsRejection() {
        Map<String, Surface> server = Map.of("oldmod:missing_tile", new Surface(1.2, 6.0));
        var before = BlockSurfaceCatalog.reconcileEntries(REGISTRY, server, BlockSurfaceCatalogTest::modName);
        assertEquals(REGISTRY.size() + 1, before.size());
        assertTrue(before.getLast()
                         .missing());

        // The player resets the row: it is gone from what the screen shows before the server answers.
        var afterReset = BlockSurfaceCatalog.reconcileEntries(REGISTRY, Map.of(), BlockSurfaceCatalogTest::modName);
        assertEquals(REGISTRY, afterReset);

        // The server turns the reset down, so its table still holds the row.
        assertEquals(before, BlockSurfaceCatalog.reconcileEntries(REGISTRY, server, BlockSurfaceCatalogTest::modName));
    }

    @Test
    void reconcileDropsARowAnotherPlayerRemoved() {
        var server = new HashMap<String, Surface>();
        server.put("oldmod:missing_tile", new Surface(1.2, 6.0));
        server.put("gone:slab", new Surface(0.4, 3.0));
        assertEquals(REGISTRY.size() + 2,
                     BlockSurfaceCatalog.reconcileEntries(REGISTRY, server, BlockSurfaceCatalogTest::modName)
                                        .size());

        server.remove("oldmod:missing_tile");
        var entries = BlockSurfaceCatalog.reconcileEntries(REGISTRY, server, BlockSurfaceCatalogTest::modName);
        assertEquals(REGISTRY.size() + 1, entries.size());
        assertEquals("gone:slab",
                     entries.getLast()
                            .id());
    }

    @Test
    void layoutFitsInsideBoundsWithoutOverlapAcrossScreenSizes() {
        int[] widths = {320, 427, 480, 640, 854, 1280};
        int[] heights = {240, 270, 360, 480, 720};
        for (int w : widths) {
            for (int h : heights) {
                Layout layout = BlockSurfaceCatalog.computeLayout(w, h);
                String tag = w + "x" + h;

                assertInside(layout.searchBox(), 0, 0, w, h, tag + " searchBox");
                assertInside(layout.filterButton(), 0, 0, w, h, tag + " filterButton");
                assertInside(layout.listPanel(), 0, 0, w, h, tag + " listPanel");
                assertInside(layout.detailPanel(), 0, 0, w, h, tag + " detailPanel");
                assertInside(layout.resetAllButton(), 0, 0, w, h, tag + " resetAll");
                assertInside(layout.copyJsonButton(), 0, 0, w, h, tag + " copyJson");
                assertInside(layout.doneButton(), 0, 0, w, h, tag + " done");

                assertNoOverlap(layout.searchBox(), layout.filterButton(), tag + " top bar");
                assertNoOverlap(layout.listPanel(), layout.detailPanel(), tag + " panes");
                assertNoOverlap(layout.listViewport(), layout.scrollbar(), tag + " list vs scrollbar");
                assertInside(layout.listViewport(), layout.listPanel(), tag + " viewport in listPanel");
                assertInside(layout.scrollbar(), layout.listPanel(), tag + " scrollbar in listPanel");

                assertInside(layout.detailIcon(), layout.detailPanel(), tag + " detailIcon");
                assertInside(layout.frictionSlider(), layout.detailPanel(), tag + " frictionSlider");
                assertInside(layout.frictionInput(), layout.detailPanel(), tag + " frictionInput");
                assertInside(layout.gripSlider(), layout.detailPanel(), tag + " gripSlider");
                assertInside(layout.gripInput(), layout.detailPanel(), tag + " gripInput");
                assertInside(layout.resetBlockButton(), layout.detailPanel(), tag + " resetBlock");

                assertNoOverlap(layout.frictionSlider(), layout.frictionInput(), tag + " friction row");
                assertNoOverlap(layout.gripSlider(), layout.gripInput(), tag + " grip row");
                assertNoOverlap(layout.detailIcon(), layout.frictionSlider(), tag + " icon vs friction");
                assertNoOverlap(layout.frictionSlider(), layout.gripSlider(), tag + " friction vs grip");
                assertNoOverlap(layout.gripSlider(), layout.resetBlockButton(), tag + " grip vs resetBlock");

                for (int i = 0; i < layout.presetButtons()
                                          .size(); i++) {
                    Rect preset = layout.presetButtons()
                                        .get(i);
                    assertInside(preset, layout.detailPanel(), tag + " preset " + i);
                    assertNoOverlap(preset, layout.frictionSlider(), tag + " preset vs friction");
                    assertNoOverlap(preset, layout.gripSlider(), tag + " preset vs grip");
                    if (i > 0) {
                        assertNoOverlap(layout.presetButtons()
                                              .get(i - 1),
                                        preset,
                                        tag + " preset pair " + i);
                    }
                }

                assertNoOverlap(layout.listPanel(), layout.resetAllButton(), tag + " list vs footer");
                assertNoOverlap(layout.detailPanel(), layout.doneButton(), tag + " detail vs footer");
                assertNoOverlap(layout.resetAllButton(), layout.copyJsonButton(), tag + " footer 1-2");
                assertNoOverlap(layout.copyJsonButton(), layout.doneButton(), tag + " footer 2-3");
            }
        }
    }

    private static void assertInside(Rect child, Rect parent, String label) {
        assertInside(child, parent.x(), parent.y(), parent.right(), parent.bottom(), label);
    }

    private static void assertInside(Rect r, int minX, int minY, int maxX, int maxY, String label) {
        assertTrue(r.width() > 0 && r.height() > 0, label + " non-positive size: " + r);
        assertTrue(r.x() >= minX && r.y() >= minY && r.right() <= maxX && r.bottom() <= maxY,
                   label + " out of bounds: " + r + " vs [" + minX + "," + minY + "," + maxX + "," + maxY + "]");
    }

    private static void assertNoOverlap(Rect a, Rect b, String label) {
        boolean separated = a.right() <= b.x() || b.right() <= a.x() || a.bottom() <= b.y() || b.bottom() <= a.y();
        assertTrue(separated, label + " overlaps: " + a + " and " + b);
    }
}
