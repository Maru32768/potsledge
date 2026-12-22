package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Predicate;

record HammerStrike(BlockPos pos, BlockState block, Direction face) {
    record Origin(Vec3 shoulder, Vec3 eye) {
        boolean inRange(BlockPos pos, double range) {
            return new AABB(pos).distanceToSqr(eye) < range * range;
        }
    }

    // Vanilla moves the passenger only after the pot has drained all queued poses for this tick.
    static Origin origin(Vec3 start, float tilt, State end, double eyeHeight) {
        var strike = Objects.requireNonNull(end.strike());
        double t = (double) strike.step() / HammerPhysics.STEPS;
        Vec3 base = start.lerp(new Vec3(end.x(), end.y(), end.z()), t);
        double side = PotPhysicsState.SHOULDER * Math.sin(tilt + t * (end.tilt() - tilt));
        var plane = new PlaneBasis(strike.yaw());
        return new Origin(base.add(side * plane.ux(), PotPhysicsState.SHOULDER, side * plane.uz()),
                          base.add(0, PotEntity.SEAT_Y + eyeHeight, 0));
    }

    static void apply(PotEntity pot, ServerPlayer driver, State state, Origin origin) {
        Strike strike = state.strike();
        if (strike == null || driver.isSpectator()) {
            return;
        }
        var plane = new PlaneBasis(strike.yaw());
        if (!reachable(origin.shoulder, plane, strike)) {
            return;
        }
        Vec3 head = new Vec3(strike.x(), strike.y(), strike.z());
        ServerLevel level = driver.serverLevel();
        var context = CollisionContext.of(pot);
        var hit = find(level, level::isLoaded, context, plane, head, state.block());
        if (hit == null || !allowed(driver, level, origin, hit.pos)) {
            return;
        }
        if (!unobstructed(level, origin.shoulder, head, context)) {
            return;
        }
        hit.activate(level, driver, origin, head, state.impact());
    }

    static boolean unobstructed(BlockGetter level, Vec3 shoulder, Vec3 head, CollisionContext context) {
        // The ray ends at the head's centre. Even the struck block can hide a button on its far face.
        return level.clip(new ClipContext(shoulder, head, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context))
                    .getType() == HitResult.Type.MISS;
    }

    static boolean reachable(Vec3 shoulder, PlaneBasis plane, Strike strike) {
        if (strike.step() < 1 || strike.step() > HammerPhysics.STEPS) {
            return false;
        }
        double dx = strike.x() - shoulder.x, dz = strike.z() - shoulder.z;
        double length = shoulder.distanceTo(new Vec3(strike.x(), strike.y(), strike.z()));
        return length >= PotPhysicsState.MIN - .15 && length <= PotPhysicsState.MAX + .15
                && Math.abs(dx * plane.nx() + dz * plane.nz()) <= .15;
    }

    private static boolean allowed(ServerPlayer driver, ServerLevel level, Origin origin, BlockPos pos) {
        return origin.inRange(pos, driver.blockInteractionRange()) && level.mayInteract(driver, pos)
                && driver.mayInteract(level, pos);
    }

    static @Nullable HammerStrike find(BlockGetter level,
                                       Predicate<BlockPos> loaded,
                                       CollisionContext context,
                                       PlaneBasis plane,
                                       Vec3 head,
                                       int blockId) {
        record Contact(HammerStrike hit, double surface, double distance) {
        }
        var contacts = new ArrayList<Contact>();
        Contact reported = null;
        // Fences and walls can extend above their own cell.
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(head.add(-.6, -1.2, -.6)),
                                              BlockPos.containing(head.add(.6, .2, .6)))) {
            if (!loaded.test(pos)) {
                continue;
            }
            var state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            for (var local : state.getCollisionShape(level, pos, context)
                                  .toAabbs()) {
                var box = local.move(pos);
                Direction face = contact(plane, head, box);
                if (face == null) {
                    continue;
                }
                double surface = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(face.getAxis())
                        : box.min(face.getAxis());
                var contact = new Contact(new HammerStrike(pos.immutable(), state, face),
                                          surface,
                                          box.distanceToSqr(head));
                contacts.add(contact);
                if (Block.getId(state) == blockId && (reported == null || contact.distance < reported.distance)) {
                    reported = contact;
                }
            }
        }
        // The solver reports the grippiest block on a shared face. The head can be over its neighbour.
        if (reported == null) {
            return null;
        }
        Contact nearest = reported;
        for (var candidate : contacts) {
            if (candidate.hit.face == reported.hit.face && candidate.surface == reported.surface
                    && candidate.distance < nearest.distance) {
                nearest = candidate;
            }
        }
        return nearest.hit;
    }

    static @Nullable Direction contact(PlaneBasis plane, Vec3 head, AABB box) {
        var slice = plane.sliceAabb(box.minX - head.x,
                                    box.maxX - head.x,
                                    box.minZ - head.z,
                                    box.maxZ - head.z,
                                    box.minY - head.y,
                                    box.maxY - head.y,
                                    PotPhysicsState.WIDTH / 2,
                                    0,
                                    0,
                                    0);
        if (slice == null) {
            return null;
        }
        double u = Math.max(slice.left(), -slice.right()), v = Math.max(slice.bottom(), -slice.top());
        if (Math.abs(Math.max(u, v) - PotPhysicsState.HEAD) > .025) {
            return null;
        }
        if (v >= u) {
            return slice.top() < 0 ? Direction.UP : Direction.DOWN;
        }
        // Undo sliceAabb's inset to find the face that the plane entered, even on an off-centre block.
        double edge = slice.left() > 0 ? slice.left() - PotPhysicsState.WIDTH / 2
                : slice.right() + PotPhysicsState.WIDTH / 2;
        double x = head.x + edge * plane.ux(), z = head.z + edge * plane.uz();
        return Direction.getNearest(x - Math.clamp(x, box.minX, box.maxX), 0, z - Math.clamp(z, box.minZ, box.maxZ));
    }

    private void activate(ServerLevel level, ServerPlayer driver, Origin origin, Vec3 head, float impact) {
        // Buttons and levers have an outline but no collision. The solver reports their support instead.
        BlockPos adjacent = pos.relative(face);
        if (level.isLoaded(adjacent)) {
            var state = level.getBlockState(adjacent);
            if (state.is(Blocks.LEVER) && touchesSwitch(level, adjacent, state, head)) {
                if (allowed(driver, level, origin, adjacent) && !level.getBlockTicks()
                                                                      .hasScheduledTick(adjacent, Blocks.LEVER)) {
                    ((LeverBlock) Blocks.LEVER).pull(state, level, adjacent, null);
                    // A vanilla lever's tick does nothing, so its pending tick can guard against rebounds.
                    level.scheduleTick(adjacent, Blocks.LEVER, 5);
                }
                return;
            }
            if (state.is(BlockTags.BUTTONS) && state.getBlock() instanceof ButtonBlock button
                    && touchesSwitch(level, adjacent, state, head)) {
                if (allowed(driver, level, origin, adjacent) && !state.getValue(ButtonBlock.POWERED)) {
                    button.press(state, level, adjacent, null);
                }
                return;
            }
        }
        if (block.is(Blocks.BELL)) {
            ((BellBlock) Blocks.BELL).attemptToRing(driver,
                                                    level,
                                                    pos,
                                                    face.getAxis()
                                                        .isHorizontal() ? face : null);
        } else if (block.is(Blocks.NOTE_BLOCK)) {
            block.attack(level, pos, driver);
        } else {
            if (block.is(Blocks.TARGET) && !level.getBlockTicks()
                                                 .hasScheduledTick(pos, Blocks.TARGET)) {
                level.setBlock(pos, block.setValue(BlockStateProperties.POWER, power(impact)), Block.UPDATE_ALL);
                level.scheduleTick(pos, Blocks.TARGET, 8);
            }
            level.gameEvent(GameEvent.HIT_GROUND, pos, GameEvent.Context.of(driver, block));
        }
    }

    boolean touchesSwitch(BlockGetter level, BlockPos adjacent, BlockState state, Vec3 head) {
        Direction outward = switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        };
        return face == outward && new AABB(head, head).inflate(PotPhysicsState.HEAD)
                                                      .intersects(state.getShape(level, adjacent)
                                                                       .bounds()
                                                                       .move(adjacent));
    }

    static int power(float impact) {
        return 1 + Math.round(14 * Math.clamp((impact - PotEntity.STRIKE) / (40 - PotEntity.STRIKE), 0, 1));
    }
}
