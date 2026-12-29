package dev.marulabs.potsledge.physics;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    // block is a tag the caller picks to tell its blocks apart, handed back in HammerPhysics.Impact; 0 is none.
    record Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block,
            boolean springy) {
        public Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block) {
            this(left, bottom, right, top, friction, gripSpeed, block, false);
        }

        public Box asSpringy() {
            return new Box(left, bottom, right, top, friction, gripSpeed, block, true);
        }
    }

    List<Box> slice(PotPhysicsState state);
}
