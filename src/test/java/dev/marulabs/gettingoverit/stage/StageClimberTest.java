package dev.marulabs.gettingoverit.stage;

import dev.marulabs.gettingoverit.physics.CollisionWorld;
import dev.marulabs.gettingoverit.physics.CollisionWorld.Box;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StageClimberTest {
    private static final Box FLOOR = new Box(-100, -1, 100, 0, .8);

    @Test void replaysPlainStrokesUpATwoBlockStep(@TempDir Path dir) throws Exception {
        var boxes = List.of(FLOOR, new Box(2, 0, 30, 2, .8));
        CollisionWorld world = s -> boxes;
        var climber = new StageClimber(new int[] {0, 0}, new int[] {3, 2}, 1);
        var result = climber.search(world, 4096);
        assertTrue(result.reached());
        for (var move : result.route()) {
            if (move.moving() == 0) assertEquals(0, move.u() * move.u() + move.v() * move.v());
            else {
                assertTrue(move.moving() >= 1);
                assertTrue(Math.hypot(move.u(), move.v()) <= Math.min(900, 800 * move.moving()));
            }
        }
        climber.prove(result.route(), dir.resolve("route.txt"), world);
        assertThrows(IllegalStateException.class, () -> climber.prove(List.of(), dir.resolve("empty.txt"), world));
    }

    @Test void givesUpInsideAClosedBox() throws Exception {
        var box = List.of(FLOOR, new Box(-3, 0, -2, 3, .8), new Box(3, 0, 4, 3, .8), new Box(-3, 3, 4, 4, .8));
        var climber = new StageClimber(new int[] {0, 0}, new int[] {0, 4}, 1);
        var result = climber.search(s -> box, 64);
        assertFalse(result.reached());
        assertEquals(64, result.trials());
    }
}
