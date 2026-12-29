package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.HammerPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import static java.lang.Math.*;

public sealed interface CourseMotion {
    boolean valid();

    void sweep(BlockState state, BlockPos pos, long startTick, long tick, double fraction, Consumer<MovingPart> parts);

    record Cleats(int spacing) implements CourseMotion {
        public static final Cleats DEFAULT = new Cleats(70);
        public static final double WIDTH = .125;
        public static final double HEIGHT = .25;

        @Override
        public boolean valid() {
            return spacing >= 20 && spacing <= 1600;
        }

        @Override
        public void sweep(BlockState state,
                          BlockPos pos,
                          long startTick,
                          long tick,
                          double fraction,
                          Consumer<MovingPart> parts) {
            var profile = state.getBlock() instanceof RampBlock ramp ? ramp.profile(state)
                    : new RampProfile(state.getValue(BlockStateProperties.HORIZONTAL_FACING),
                                      false,
                                      ConveyorBlock.THICKNESS,
                                      0);
            boolean wall = state.getBlock() instanceof ConveyorBlock conveyor && conveyor.wall();
            sweep(profile, wall, ConveyorBlock.speed(state), pos, tick, fraction, parts);
        }

        void sweep(RampProfile profile,
                   boolean wall,
                   int speed,
                   BlockPos pos,
                   long tick,
                   double fraction,
                   Consumer<MovingPart> parts) {
            if (!valid()) {
                return;
            }
            int sx = profile.facing()
                            .getStepX(),
                    sz = profile.facing()
                                .getStepZ();
            double g = profile.rise(), norm = hypot(1, g);
            double start = g == 0 ? 0 : profile.start();
            double end = g == 0 ? 1 : profile.end();
            double distance = wall ? pos.getY()
                    : (sx * (pos.getX() + .5) + sz * (pos.getZ() + .5) - .5 + g * (pos.getY() + profile.base())) / norm;
            // In one tick the belt advances 5 * speed hundredths. Reducing the integer time first
            // preserves the fractional tick even when the world has run for a very long time.
            double phase = (floorMod(tick, spacing) + fraction) * speed * 5;
            double offset = IEEEremainder(phase - (distance + start * norm) * 100, spacing) / 100;
            var velocity = wall ? new Vec3(0, speed, 0)
                    : new Vec3(sx * speed / norm, g * speed / norm, sz * speed / norm);
            double length = (end - start) * norm;
            double half = WIDTH / 2, dt = HammerPhysics.STEP_DT;
            for (double center = offset; center - half + min(0, speed * dt) < length; center += spacing / 100.0) {
                double from = max(0, ((speed > 0 ? -half : length + half) - center) / speed);
                double until = min(dt, ((speed > 0 ? length + half : -half) - center) / speed);
                if (until - from < 1e-10) {
                    continue;
                }
                // A step advances at most 0.0125 blocks, so only one edge can cross a cell boundary.
                double split = ((center < length / 2 ? half : length - half) - center) / speed;
                var first = geometry(profile, wall, sx, sz, start, length, norm, center + speed * from);
                var last = geometry(profile, wall, sx, sz, start, length, norm, center + speed * until);
                if (split > from + 1e-10 && split < until - 1e-10) {
                    var middle = geometry(profile, wall, sx, sz, start, length, norm, center + speed * split);
                    parts.accept(new MovingPart(first, sx * g, sz * g, velocity, middle, from, split));
                    first = middle;
                    from = split;
                }
                parts.accept(new MovingPart(first, sx * g, sz * g, velocity, last, from, until));
            }
        }

        private static AABB geometry(RampProfile profile,
                                     boolean wall,
                                     int sx,
                                     int sz,
                                     double start,
                                     double length,
                                     double norm,
                                     double center) {
            double a = start + clamp(center - WIDTH / 2, 0, length) / norm;
            double b = start + clamp(center + WIDTH / 2, 0, length) / norm;
            double from = wall ? ConveyorBlock.THICKNESS : a;
            double to = wall ? from + HEIGHT : b;
            double low = sx + sz > 0 ? from : 1 - to, high = sx + sz > 0 ? to : 1 - from;
            double y = wall ? a : profile.height(sx + sz > 0 ? a : b) - (profile.ceiling() ? HEIGHT : 0);
            double top = wall ? b : y + HEIGHT;
            return sx != 0 ? new AABB(low, y, 0, high, top, 1) : new AABB(0, y, low, 1, top, high);
        }
    }

    record Travel(int amplitude, int period) implements CourseMotion {
        public static final Travel DEFAULT = new Travel(100, 100);
        public static final int MAX_AMPLITUDE = 400;
        public static final int MIN_PERIOD = 20;

        @Override
        public boolean valid() {
            return amplitude >= 1 && amplitude <= MAX_AMPLITUDE && period >= MIN_PERIOD && period <= 1200;
        }

        double offset(long startTick, long tick, double fraction) {
            int elapsed = floorMod(floorMod(tick, period) - floorMod(startTick, period), period);
            return amplitude / 100.0 * sin((elapsed + fraction) * (2 * PI / period));
        }

        public MovingPart plate(Direction.Axis axis, long startTick, long tick, double fraction) {
            double position = offset(startTick, tick, fraction);
            double next = offset(startTick, tick, fraction + 1.0 / HammerPhysics.STEPS);
            double speed = (next - position) / HammerPhysics.STEP_DT;
            var direction = Vec3.atLowerCornerOf(Direction.get(Direction.AxisDirection.POSITIVE, axis)
                                                          .getNormal());
            var box = new AABB(0, .5, 0, 1, .6875, 1).move(direction.scale(position));
            return new MovingPart(box, 0, 0, direction.scale(speed));
        }

        @Override
        public void sweep(BlockState state,
                          BlockPos pos,
                          long startTick,
                          long tick,
                          double fraction,
                          Consumer<MovingPart> parts) {
            parts.accept(plate(state.getValue(RotatedPillarBlock.AXIS), startTick, tick, fraction));
        }
    }
}
