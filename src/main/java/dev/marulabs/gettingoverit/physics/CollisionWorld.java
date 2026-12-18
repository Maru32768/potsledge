package dev.marulabs.gettingoverit.physics;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    record Box(double left, double bottom, double right, double top, double friction) {}
    List<Box> slice(PotPhysicsState state);
}
