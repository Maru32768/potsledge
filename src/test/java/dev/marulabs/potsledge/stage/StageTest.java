package dev.marulabs.potsledge.stage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StageTest {
    private static final List<String> COURSE = List.of("; a comment",
                                                       "S minecraft:stone",
                                                       "o minecraft:air",
                                                       "start 0 0",
                                                       "goal 3 2",
                                                       "@ 1 0",
                                                       "|..S|",
                                                       "|SSS|",
                                                       "@ 2 0",
                                                       "|o|",
                                                       "@ 1 1 -4 -2",
                                                       "|S.|",
                                                       "@ 3 0 0 0",
                                                       "|o|");

    @Test
    void laterViewsGoOverEarlierOnes() {
        var blocks = Stage.parse(COURSE)
                          .blocks();
        assertEquals("minecraft:stone", blocks.get(List.of(1, 0, 1)));
        assertEquals("minecraft:stone", blocks.get(List.of(3, 1, 2)));
        assertEquals("minecraft:air", blocks.get(List.of(2, 0, 1)), "the air of the second view carves the first");
        assertNull(blocks.get(List.of(1, 1, 1)), "scenery behind the lane is not in it");
        assertEquals("minecraft:stone", blocks.get(List.of(1, 1, -3)));
        assertEquals("minecraft:air", blocks.get(List.of(3, 0, 0)));
        assertEquals("minecraft:stone", blocks.get(List.of(3, 0, 1)), "a view one row deep leaves the others");
    }

    @Test
    void aViewLookingEastRunsSouthAndFillsAcrossX() {
        var stage = Stage.parse(List.of("S minecraft:stone",
                                        "start 0 0",
                                        "goal 0 0",
                                        "turn 5 1 7 90",
                                        "@z 3 0 4 6",
                                        "|.S|",
                                        "|SS|"));
        assertEquals(List.of("fill 4 -59 4 6 -59 4 minecraft:stone", "fill 4 -60 3 6 -60 4 minecraft:stone"),
                     StageDatapack.fills(stage)
                                  .reversed());
        assertEquals("minecraft:stone",
                     stage.blocks()
                          .get(List.of(5, 1, 4)));
        assertNull(stage.blocks()
                        .get(List.of(5, 1, 3)));
        assertArrayEquals(new int[]{4, -60, 3, 6, -59, 4}, stage.bounds());
        assertEquals(new Stage.Turn(5, 1, 7, 90),
                     stage.turns()
                          .getFirst());
        String check = StageDatapack.check(stage, block -> block);
        assertTrue(check.contains("execute unless block 5 -59 3 minecraft:air run say the course differs from its drawing at 5 1 3\n"),
                   check);
        assertTrue(check.contains("execute unless block 5 -59 4 minecraft:stone run say"), check);
    }

    @Test
    void eachRunOfABlockIsOneFillAcrossItsDepth() {
        assertEquals(List.of("fill 1 -60 0 3 -60 2 minecraft:stone",
                             "fill 3 -59 0 3 -59 2 minecraft:stone",
                             "fill 2 -60 0 2 -60 2 minecraft:air",
                             "fill 1 -59 -4 1 -59 -2 minecraft:stone",
                             "fill 3 -60 0 3 -60 0 minecraft:air"),
                     StageDatapack.fills(Stage.parse(COURSE)));
    }

    @Test
    void clearsOnlyTheCourseAndNeverTheGround() {
        var course = new java.util.ArrayList<>(COURSE);
        course.addAll(List.of("@ 0 -1", "|S|"));
        assertTrue(StageDatapack.functions(Stage.parse(course))
                                .get("place")
                                .startsWith("fill 0 -60 -4 3 -59 2 air\n"));
    }

    @Test
    void aBoxTooLargeForOneFillGoesInAsHalves() {
        var wide = Stage.parse(List.of("S minecraft:stone",
                                       "start 0 0",
                                       "goal 0 0",
                                       "@ 0 0 191 0",
                                       "|" + "S".repeat(192) + "|"));
        assertEquals(List.of("fill 0 -60 0 95 -60 191 minecraft:stone", "fill 96 -60 0 191 -60 191 minecraft:stone"),
                     StageDatapack.fills(wide));
    }

    @Test
    void aCourseWhollyBelowTheGroundClearsNothing() {
        var pit = Stage.parse(List.of("o minecraft:air", "start 0 0", "goal 0 0", "@ 0 -1", "|o|"));
        assertTrue(StageDatapack.functions(pit)
                                .get("place")
                                .startsWith("fill 0 -61 0 0 -61 2 minecraft:air\n"));
    }

    @Test
    void removesOnlyThePotsAndItemsInsideTheCourse() {
        String place = StageDatapack.functions(Stage.parse(COURSE))
                                    .get("place");
        assertTrue(place.contains("kill @e[type=potsledge:pot,x=1,y=-60,z=-4,dx=2,dy=1,dz=6]\n"), place);
        assertTrue(place.contains("kill @e[type=item,x=1,y=-60,z=-4,dx=2,dy=1,dz=6]\n"), place);
    }

    @Test
    void checksEveryPlaceOfTheLaneEvenAnEmptyOne() {
        String check = StageDatapack.check(Stage.parse(COURSE), block -> block + "[spelled]");
        assertTrue(check.contains("execute unless block 3 -59 1 minecraft:stone[spelled] run say"), check);
        assertTrue(check.contains("execute unless block 2 -60 1 minecraft:air[spelled] run say"),
                   "a hole a view carved");
        assertTrue(check.contains("execute unless block 1 -59 1 minecraft:air[spelled] run say"),
                   "a place no view drew");
    }

    @Test
    void theCourseInTheRepositoryStandsOnItsBlocks() throws Exception {
        var course = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        var blocks = course.blocks();
        int lane = Stage.LANE / 2;
        assertNull(blocks.get(List.of(course.start()
                                            .x(),
                                      course.start()
                                            .y(),
                                      lane)),
                   "the pot starts in a block");
        assertNull(blocks.get(List.of(course.goal()
                                            .x(),
                                      course.goal()
                                            .y(),
                                      lane)),
                   "the goal is in a block");
        assertNotNull(blocks.get(List.of(course.goal()
                                               .x(),
                                         course.goal()
                                               .y() - 1,
                                         lane)),
                      "the goal has no floor");
        for (var view : course.views()) {
            assertTrue(view.y() >= 0,
                       "a view below the ground triggers StageDatapack.functions()'s ground-clearing shortcut: "
                               + view);
        }
        for (var turn : course.turns()) {
            assertNull(blocks.get(List.of(turn.x(), turn.y(), turn.z())), "a turn is in a block: " + turn);
            assertNotNull(blocks.get(List.of(turn.x(), turn.y() - 1, turn.z())), "a turn has no floor: " + turn);
        }
    }

    @Test
    void onlyTheLastLegOfTheDemoDropsAPotToTheGround() throws IOException {
        var blocks = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")))
                          .blocks();
        for (int along = 17; along <= 47; along++) {
            for (int across = 0; across < Stage.LANE; across++) {
                assertNotNull(blocks.get(List.of(along, 44, 12 + across)), "a hole under the way east at x " + along);
                if (along <= 32) {
                    int z = along - 14;
                    assertNotNull(blocks.get(List.of(21 + across, 44, z)), "a hole under the way south at z " + z);
                }
            }
        }
        for (int across = 0; across < Stage.LANE; across++) {
            assertNotNull(blocks.get(List.of(21 + across, 48, 18)), "no wall past the way south");
            assertNotNull(blocks.get(List.of(17, 48, 12 + across)), "no wall behind the way east");
            assertNotNull(blocks.get(List.of(47, 52, 12 + across)), "no wall past the way east");
        }
        assertNull(blocks.get(List.of(41, 44, 9)));
    }

    @Test
    void namesTheLineOfACharacterWithoutABlock() {
        var e = assertThrows(IllegalArgumentException.class, () -> Stage.parse(List.of("@ 0 0", "|x|")));
        assertTrue(e.getMessage()
                    .startsWith("line 2: no block for 'x'"),
                   e.getMessage());
    }
}
