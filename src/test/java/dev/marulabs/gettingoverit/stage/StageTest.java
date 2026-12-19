package dev.marulabs.gettingoverit.stage;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class StageTest {
    private static final List<String> COURSE = List.of(
            "; a comment", "S minecraft:stone", "o minecraft:air", "start 0 0", "goal 3 2",
            "@ 1 0", "|..S|", "|SSS|",
            "@ 2 0", "|o|",
            "@ 1 1 -4 -2", "|S.|",
            "@ 3 0 0 0", "|o|");

    @Test void laterViewsGoOverEarlierOnesInTheLane() {
        var lane = Stage.parse(COURSE).lane();
        assertEquals("minecraft:stone", lane.get(List.of(1, 0)));
        assertEquals("minecraft:stone", lane.get(List.of(3, 1)));
        assertNull(lane.get(List.of(2, 0)), "the air of the second view carves the first");
        assertNull(lane.get(List.of(1, 1)), "scenery behind the lane is not in it");
        assertEquals("minecraft:stone", lane.get(List.of(3, 0)), "the pot does not touch the lane's back row");
    }

    @Test void eachRunOfABlockIsOneFillAcrossItsDepth() {
        assertEquals(List.of(
                "fill 1 -60 0 3 -60 2 minecraft:stone", "fill 3 -59 0 3 -59 2 minecraft:stone",
                "fill 2 -60 0 2 -60 2 minecraft:air", "fill 1 -59 -4 1 -59 -2 minecraft:stone",
                "fill 3 -60 0 3 -60 0 minecraft:air"), Stage.parse(COURSE).fills());
    }

    @Test void clearsOnlyTheCourseAndNeverTheGround() {
        var course = new java.util.ArrayList<>(COURSE);
        course.addAll(List.of("@ 0 -1", "|S|"));
        assertTrue(Stage.parse(course).functions().get("place").startsWith("fill 0 -60 -4 3 -59 2 air\n"));
    }

    @Test void namesTheLineOfACharacterWithoutABlock() {
        var e = assertThrows(IllegalArgumentException.class, () -> Stage.parse(List.of("@ 0 0", "|x|")));
        assertTrue(e.getMessage().startsWith("line 2: no block for 'x'"), e.getMessage());
    }
}
