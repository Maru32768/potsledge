package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StageClimberTest {
    // Boxes are measured from where the pot starts, the middle of the block at x = 0.
    private static final Box FLOOR = ground(-100, -1, 100, 0);

    private static Box ground(double left, double bottom, double right, double top) {
        var p = PhysicsParams.DEFAULT;
        return new Box(left, bottom, right, top, p.stoneFriction(), p.gripSpeed(), 0);
    }

    private static PotPhysicsState start() {
        return new PotPhysicsState(.5, 0, 0, 0);
    }

    @Test
    void replaysPlainStrokesUpATwoBlockStep(@TempDir Path dir) throws Exception {
        var boxes = List.of(FLOOR, ground(1.5, 0, 29.5, 2));
        CollisionWorld world = s -> boxes;
        var climber = new StageClimber(StageClimberTest::start, List.of(), new int[]{3, 2, 0}, 0, 1);
        var result = climber.search(world, 4096);
        assertTrue(result.reached());
        for (var step : result.route()) {
            var move = (StageClimber.Stroke) step;
            if (move.moving() == 0) {
                assertEquals(0, move.u() * move.u() + move.v() * move.v());
            } else {
                assertTrue(move.moving() >= 1);
                assertTrue(Math.hypot(move.u(), move.v()) <= Math.min(900, 800 * move.moving()));
            }
        }
        climber.prove(result.route(), dir.resolve("route.txt"), world);
        assertThrows(IllegalStateException.class, () -> climber.prove(List.of(), dir.resolve("empty.txt"), world));
    }

    @Test
    void givesUpInsideAClosedBox() throws Exception {
        var box = List.of(FLOOR, ground(-3, 0, -2, 3), ground(3, 0, 4, 3), ground(-3, 3, 4, 4));
        var climber = new StageClimber(StageClimberTest::start, List.of(), new int[]{0, 4, 0}, 0, 1);
        var result = climber.search(s -> box, 64);
        assertFalse(result.reached());
        assertEquals(64, result.trials());
    }

    // The step is there only for a plane that faces south, and it lies to the south of where the pot starts.
    @Test
    void turnsItsPlaneWhereTheCourseDoes(@TempDir Path dir) throws Exception {
        var east = List.of(FLOOR);
        var south = List.of(FLOOR, ground(1.5, 0, 29.5, 2));
        CollisionWorld world = s -> s.plane.yawDeg() == 90 ? south : east;
        var climber = new StageClimber(StageClimberTest::start,
                                       List.of(new Stage.Turn(2, 0, 0, 90)),
                                       new int[]{2, 2, 3},
                                       0,
                                       1);
        var result = climber.search(world, 8192);
        assertTrue(result.reached());
        assertEquals(1,
                     result.route()
                           .stream()
                           .filter(move -> move instanceof StageClimber.Turn)
                           .count());
        climber.prove(result.route(), dir.resolve("route.txt"), world);
        var unturned = result.route()
                             .stream()
                             .filter(move -> move instanceof StageClimber.Stroke)
                             .toList();
        assertThrows(IllegalStateException.class, () -> climber.prove(unturned, dir.resolve("unturned.txt"), world));
    }
}
