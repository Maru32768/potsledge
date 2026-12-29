package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.MAX_POT_SPEED;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

class SmallLedgeTest {
    @Test
    void potAndHammerCannotCrossAPixelAtFullSpeed() {
        for (double size : new double[]{1.0 / 16, .01}) {
            var terrain = List.of(new Box(0, 0, size, size, 1, 1, 42));
            var pot = new PotPhysicsState(0, .1, 0, 0);
            pot.vv = -MAX_POT_SPEED;
            var landing = HammerPhysics.substep(pot, terrain, 0, 0, PhysicsParams.DEFAULT);
            assertEquals(size, pot.v, 1e-8);
            assertTrue(landing.potSpeed() > 110);

            for (int side : new int[]{-1, 1}) {
                var swing = new PotPhysicsState(0, -SHOULDER + size / 2, 0, 0);
                swing.u = (side > 0 ? size : 0) + side * (1.5 + HEAD + .01);
                swing.setHeadOffset(-side * 1.5, 0);
                swing.aim(swing.headRelU(), 0);
                swing.vu = -side * MAX_POT_SPEED;
                var hit = HammerPhysics.substep(swing, terrain, 0, 0, PhysicsParams.DEFAULT);
                assertEquals(42, hit.strikeBlock());
                assertTrue(hit.speed() > 110);
                assertTrue(side * (swing.headU() - size / 2) >= HEAD + size / 2 - 1e-8);

                var vertical = new PotPhysicsState(0, (side > 0 ? size : 0) + side * (HEAD + .01) - SHOULDER, 0, 0);
                vertical.u = size / 2 - 1.5;
                vertical.setHeadOffset(1.5, 0);
                vertical.aim(1.5, 0);
                vertical.vv = -side * MAX_POT_SPEED;
                var strike = HammerPhysics.substep(vertical, terrain, 0, 0, PhysicsParams.DEFAULT);
                assertEquals(42, strike.strikeBlock());
                assertTrue(strike.speed() > 110);
                assertTrue(side * (vertical.headV() - size / 2) >= HEAD + size / 2 - 1e-8);
            }
        }
    }
}
