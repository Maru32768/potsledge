package dev.marulabs.potsledge.physics;

import org.jetbrains.annotations.Nullable;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    record HeadContact(double nx, double ny, double gap) {
    }

    record Span(double left, double right) {
    }

    // An oblique cut or a clipped cleat can change its width as it moves. The material
    // velocity still governs friction, while each boundary has its own normal speed.
    record Sweep(Box end, double from, double until) {
    }

    record Belt(Face face, double speed) {
        public enum Face {
            TOP,
            BOTTOM,
            LEFT,
            RIGHT
        }

        // Positive speeds travel toward +u on a floor or ceiling and up on a wall.
        // The solver measures slip along (-ny, nx) instead.
        public double tangent(double nx, double ny) {
            return switch (face) {
                case TOP -> ny > 0 ? -speed : 0;
                case BOTTOM -> ny < 0 ? speed : 0;
                case LEFT -> ny == 0 && nx < 0 ? -speed : 0;
                case RIGHT -> ny == 0 && nx > 0 ? speed : 0;
            };
        }
    }

    // block is a tag the caller picks to tell its blocks apart, handed back in HammerPhysics.Impact; 0 is none.
    record Box(double left, double bottom, double right, double top, double friction, double gripSpeed, int block,
            boolean springy, double lowerRise, double upperRise, @Nullable Span sides, @Nullable Belt belt,
            double velocityU, double velocityV, @Nullable Sweep sweep) {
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
            this(left, bottom, right, top, friction, gripSpeed, block, springy, 0, 0, null, null, 0, 0, null);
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
                           sides,
                           belt,
                           velocityU,
                           velocityV,
                           sweep);
        }

        public Box withBelt(@Nullable Belt surface) {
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
                           sides,
                           surface,
                           velocityU,
                           velocityV,
                           sweep);
        }

        public Box withVelocity(double u, double v) {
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
                           sides,
                           belt,
                           u,
                           v,
                           sweep);
        }

        public Box sweepingTo(Box end, double from, double until) {
            if (from == 0 && until == HammerPhysics.STEP_DT && translatesTo(end, until)) {
                return this;
            }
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
                           sides,
                           belt,
                           velocityU,
                           velocityV,
                           new Sweep(end, from, until));
        }

        private boolean translatesTo(Box end, double duration) {
            double du = duration * velocityU, dv = duration * velocityV;
            return Math.abs(end.left - left - du) < 1e-10 && Math.abs(end.right - right - du) < 1e-10
                    && Math.abs(end.bottom - bottom - dv) < 1e-10 && Math.abs(end.top - top - dv) < 1e-10
                    && Math.abs(end.sideLeft() - sideLeft() - du) < 1e-10
                    && Math.abs(end.sideRight() - sideRight() - du) < 1e-10
                    && Math.abs(end.lowerRise - lowerRise) < 1e-10 && Math.abs(end.upperRise - upperRise) < 1e-10;
        }

        public boolean presentAtStart() {
            return sweep == null || sweep.from == 0;
        }

        boolean moving() {
            return sweep != null || velocityU != 0 || velocityV != 0;
        }

        Box at(double seconds) {
            if (seconds == 0 || !moving()) {
                return this;
            }
            if (sweep != null) {
                var end = sweep.end;
                if (seconds <= sweep.from) {
                    return this;
                }
                if (seconds >= sweep.until - 1e-12) {
                    return end;
                }
                double t = (seconds - sweep.from) / (sweep.until - sweep.from);
                double x0 = left + t * (end.left - left), x1 = right + t * (end.right - right);
                var span = new Span(sideLeft() + t * (end.sideLeft() - sideLeft()),
                                    sideRight() + t * (end.sideRight() - sideRight()));
                return new Box(x0,
                               bottom + t * (end.bottom - bottom),
                               x1,
                               top + t * (end.top - top),
                               friction,
                               gripSpeed,
                               block,
                               springy,
                               x1 > x0 ? lowerRise + t * (end.lowerRise - lowerRise) : 0,
                               x1 > x0 ? upperRise + t * (end.upperRise - upperRise) : 0,
                               span,
                               belt,
                               velocityU,
                               velocityV,
                               new Sweep(end, 0, sweep.until - seconds));
            }
            double du = seconds * velocityU, dv = seconds * velocityV;
            var span = sides == null ? null : new Span(sides.left() + du, sides.right() + du);
            return new Box(left + du,
                           bottom + dv,
                           right + du,
                           top + dv,
                           friction,
                           gripSpeed,
                           block,
                           springy,
                           lowerRise,
                           upperRise,
                           span,
                           belt,
                           velocityU,
                           velocityV,
                           sweep);
        }

        double normalSpeed(double nx, double ny) {
            if (sweep == null) {
                return velocityU * nx + velocityV * ny;
            }
            var end = sweep.end;
            if (ny == 0) {
                return (nx < 0 ? sideLeft() - end.sideLeft() : end.sideRight() - sideRight()) / (sweep.until
                        - sweep.from);
            }
            double dv = ny < 0 ? end.bottom - bottom : end.top - top;
            double du = nx < 0 ? end.right - right : end.left - left;
            return (du * nx + dv * ny) / (sweep.until - sweep.from);
        }

        double tangentSpeed(double nx, double ny) {
            // A horizontal support at the tip of an incline also belongs to its stationary cap.
            double driven = belt == null || (nx == 0 && inclined()) ? 0 : belt.tangent(nx, ny);
            return moving() ? driven + velocityV * nx - velocityU * ny : driven;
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
                           sides,
                           belt,
                           velocityU,
                           velocityV,
                           sweep);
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
                           new Span(Math.max(from, left), Math.min(to, right)),
                           belt,
                           velocityU,
                           velocityV,
                           sweep);
        }

        public double sideLeft() {
            return sides == null ? left : sides.left();
        }

        public double sideRight() {
            return sides == null ? right : sides.right();
        }

        double sideGap(boolean wall, double centre) {
            // Two diagonal slices can both contain the centre. Counting depth inside either one
            // would let a split in that block change which material we hear.
            double low = wall ? bottom() : left();
            double high = wall ? top() : right();
            return Math.max(0, Math.max(low - centre, centre - high));
        }

        boolean nearerThan(Box other, boolean wall, double centre) {
            double distance = sideGap(wall, centre), previous = other.sideGap(wall, centre);
            return distance < previous || (distance == previous && block < other.block);
        }

        boolean needsClip() {
            // Even a flat cap at the end of an oblique section shares a corner with a slope.
            // A predicted wall impulse there would slow the pot before it reaches the seam.
            return inclined() || sides != null || moving();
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

        public HeadContact headContact(double u, double v) {
            double half = PotPhysicsState.HEAD;
            var clip = new TerrainClip();
            double gap = clip.separation(this, u - half, v - half, u + half, v + half);
            return new HeadContact(clip.nx, clip.ny, gap);
        }

        public double topAt(double x) {
            return top + upperGrade() * (x - (upperRise > 0 ? right : left));
        }

        public double bottomAt(double x) {
            return bottom + lowerGrade() * (x - (lowerRise > 0 ? left : right));
        }
    }

    // The current frame time includes the unsimulated fraction of the next substep.
    default void beginStep(double secondsBeforeFrameEnd) {
    }

    List<Box> slice(PotPhysicsState state);
}
