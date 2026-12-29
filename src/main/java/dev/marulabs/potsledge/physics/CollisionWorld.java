package dev.marulabs.potsledge.physics;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    // block is a tag the caller picks to tell its blocks apart, handed back in HammerPhysics.Impact; 0 is none.
    record Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block,
            boolean springy, double lowerRise, double upperRise, double sideLeft, double sideRight) {
        public Box {
            if ((lowerRise != 0 || upperRise != 0) && !(right > left)) {
                throw new IllegalArgumentException("An incline must have positive width");
            }
        }

        public Box(double left,
                   double bottom,
                   double right,
                   double top,
                   double friction,
                   double gripSpeed,
                   int block,
                   boolean springy) {
            this(left, bottom, right, top, friction, gripSpeed, block, springy, 0, 0, left, right);
        }

        public Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block) {
            this(left, bottom, right, top, friction, gripSpeed, block, false);
        }

        public Box asSpringy() {
            return new Box(left,
                           bottom,
                           right,
                           top,
                           friction,
                           gripSpeed,
                           block,
                           true,
                           lowerRise,
                           upperRise,
                           sideLeft,
                           sideRight);
        }

        // Keeping the vertical extrema as bounds also covers a plate whose two edges coincide.
        public Box withRises(double lower, double upper) {
            return new Box(left,
                           bottom,
                           right,
                           top,
                           friction,
                           gripSpeed,
                           block,
                           springy,
                           lower,
                           upper,
                           sideLeft,
                           sideRight);
        }

        // In an oblique cut, the corner touching the incline can pass the end of the chord
        // before the square footprint clears the side wall.
        public Box clipSides(double from, double to) {
            return new Box(left,
                           bottom,
                           right,
                           top,
                           friction,
                           gripSpeed,
                           block,
                           springy,
                           lowerRise,
                           upperRise,
                           Math.max(from, left),
                           Math.min(to, right));
        }

        boolean needsClip() {
            return inclined() || sideLeft != left || sideRight != right;
        }

        public boolean inclined() {
            return lowerRise != 0 || upperRise != 0;
        }

        public double upperGrade() {
            return upperRise == 0 ? 0 : upperRise / (right - left);
        }

        public double lowerGrade() {
            return lowerRise == 0 ? 0 : lowerRise / (right - left);
        }

        public double topAt(double x) {
            return top + upperGrade() * (x - (upperRise > 0 ? right : left));
        }

        public double bottomAt(double x) {
            return bottom + lowerGrade() * (x - (lowerRise > 0 ? left : right));
        }
    }

    List<Box> slice(PotPhysicsState state);
}
