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

    void sample(BlockState state, BlockPos pos, long startTick, long tick, double fraction, Consumer<MovingPart> parts);

    record Cleats(int spacing) implements CourseMotion {
        public static final Cleats DEFAULT = new Cleats(70);
        public static final double WIDTH = .125;
        public static final double HEIGHT = .25;

        @Override
        public boolean valid() {
            return spacing >= 20 && spacing <= 1600;
        }

        @Override
        public void sample(BlockState state,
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
            sample(profile, wall, ConveyorBlock.speed(state), pos, tick, fraction, parts);
        }

        void sample(RampProfile profile,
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
            for (double center = offset; center - WIDTH / 2 < length; center += spacing / 100.0) {
                double a = start + max(0, center - WIDTH / 2) / norm;
                double b = start + min(length, center + WIDTH / 2) / norm;
                if (b - a < 1e-7) {
                    continue;
                }
                double from = wall ? ConveyorBlock.THICKNESS : a;
                double to = wall ? from + HEIGHT : b;
                double low = sx + sz > 0 ? from : 1 - to, high = sx + sz > 0 ? to : 1 - from;
                double y = wall ? a : profile.height(sx + sz > 0 ? a : b) - (profile.ceiling() ? HEIGHT : 0);
                double top = wall ? b : y + HEIGHT;
                var box = sx != 0 ? new AABB(low, y, 0, high, top, 1) : new AABB(0, y, low, 1, top, high);
                parts.accept(new MovingPart(box, sx * g, sz * g, velocity));
            }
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
        public void sample(BlockState state,
                           BlockPos pos,
                           long startTick,
                           long tick,
                           double fraction,
                           Consumer<MovingPart> parts) {
            parts.accept(plate(state.getValue(RotatedPillarBlock.AXIS), startTick, tick, fraction));
        }
    }
}
