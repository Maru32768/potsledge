package dev.marulabs.gettingoverit.physics;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    // block is a tag the caller picks to tell its blocks apart, handed back in HammerPhysics.Impact; 0 is none.
    record Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block) {
        public Box(double left, double bottom, double right, double top, double friction) {
            this(left, bottom, right, top, friction, PhysicsParams.DEFAULT.gripSpeed(), 0);
        }
    }

    List<Box> slice(PotPhysicsState state);
}
