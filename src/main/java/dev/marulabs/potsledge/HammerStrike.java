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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

record HammerStrike(BlockPos pos, BlockState block, Direction face) {
    static void apply(PotEntity pot, ServerPlayer driver, State state, Vec3 previousShoulder) {
        Strike strike = state.strike();
        if (previousShoulder == null || driver.isSpectator()) return;
        // A fast fall can carry the shoulder well past the hit before the end of the sync interval.
        Vec3 shoulder = previousShoulder.lerp(pot.shoulder(pot.position(), state.tilt()),
                (double) strike.step() / HammerPhysics.STEPS);
        var plane = new PlaneBasis(strike.yaw());
        if (!reachable(shoulder, plane, strike)) return;
        Vec3 head = new Vec3(strike.x(), strike.y(), strike.z());
        ServerLevel level = driver.serverLevel();
        var hit = find(level, pot, plane, head, state.block());
        if (hit == null || !allowed(driver, level, hit.pos)) return;
        if (!unobstructed(level, shoulder, head, CollisionContext.of(pot))) return;
        hit.activate(level, driver, head, state.impact());
    }

    static boolean unobstructed(BlockGetter level, Vec3 shoulder, Vec3 head, CollisionContext context) {
        // The ray ends at the head's centre. Even the struck block can hide a button on its far face.
        return level.clip(new ClipContext(shoulder, head, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, context)).getType() == HitResult.Type.MISS;
    }

    static boolean reachable(Vec3 shoulder, PlaneBasis plane, Strike strike) {
        if (strike.step() < 1 || strike.step() > HammerPhysics.STEPS) return false;
        double dx = strike.x() - shoulder.x, dz = strike.z() - shoulder.z;
        double length = shoulder.distanceTo(new Vec3(strike.x(), strike.y(), strike.z()));
        return length >= PotPhysicsState.MIN - .15 && length <= PotPhysicsState.MAX + .15
                && Math.abs(dx * plane.nx() + dz * plane.nz()) <= .15;
    }

    private static boolean allowed(ServerPlayer driver, ServerLevel level, BlockPos pos) {
        return driver.canInteractWithBlock(pos, 0) && level.mayInteract(driver, pos) && driver.mayInteract(level, pos);
    }

    private static HammerStrike find(ServerLevel level, PotEntity pot, PlaneBasis plane, Vec3 head, int blockId) {
        HammerStrike nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        var context = CollisionContext.of(pot);
        // Fences and walls can extend above their own cell.
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(head.add(-.6, -1.2, -.6)),
                BlockPos.containing(head.add(.6, .2, .6)))) {
            if (!level.isLoaded(pos)) continue;
            var state = level.getBlockState(pos);
            if (state.isAir() || Block.getId(state) != blockId) continue;
            for (var local : state.getCollisionShape(level, pos, context).toAabbs()) {
                var box = local.move(pos);
                Direction face = contact(plane, head, box);
                if (face != null && box.distanceToSqr(head) < distance) {
                    nearest = new HammerStrike(pos.immutable(), state, face);
                    distance = box.distanceToSqr(head);
                }
            }
        }
        return nearest;
    }

    static Direction contact(PlaneBasis plane, Vec3 head, AABB box) {
        var slice = plane.sliceAabb(box.minX - head.x, box.maxX - head.x, box.minZ - head.z, box.maxZ - head.z,
                box.minY - head.y, box.maxY - head.y, PotPhysicsState.WIDTH / 2, 0, 0, 0);
        if (slice == null) return null;
        double u = Math.max(slice.left(), -slice.right()), v = Math.max(slice.bottom(), -slice.top());
        if (Math.abs(Math.max(u, v) - PotPhysicsState.HEAD) > .025) return null;
        if (v >= u) return slice.top() < 0 ? Direction.UP : Direction.DOWN;
        return Direction.getNearest(head.x - Math.clamp(head.x, box.minX, box.maxX), 0,
                head.z - Math.clamp(head.z, box.minZ, box.maxZ));
    }

    private void activate(ServerLevel level, ServerPlayer driver, Vec3 head, float impact) {
        // Buttons have an outline but no collision. The solver reports their support instead.
        BlockPos adjacent = pos.relative(face);
        if (level.isLoaded(adjacent)) {
            var state = level.getBlockState(adjacent);
            if (state.is(BlockTags.WOODEN_BUTTONS) && state.getBlock() instanceof ButtonBlock button
                    && touchesButton(state, head, state.getShape(level, adjacent).bounds().move(adjacent))) {
                if (allowed(driver, level, adjacent) && !state.getValue(ButtonBlock.POWERED))
                    button.press(state, level, adjacent, null);
                return;
            }
        }
        if (block.is(Blocks.BELL)) {
            ((BellBlock) Blocks.BELL).attemptToRing(driver, level, pos, face.getAxis().isHorizontal() ? face : null);
        } else if (block.is(Blocks.NOTE_BLOCK)) {
            block.attack(level, pos, driver);
        } else {
            if (block.is(Blocks.TARGET) && !level.getBlockTicks().hasScheduledTick(pos, Blocks.TARGET)) {
                level.setBlock(pos, block.setValue(BlockStateProperties.POWER, power(impact)), Block.UPDATE_ALL);
                level.scheduleTick(pos, Blocks.TARGET, 8);
            }
            level.gameEvent(GameEvent.HIT_GROUND, pos, GameEvent.Context.of(driver, block));
        }
    }

    boolean touchesButton(BlockState state, Vec3 head, AABB outline) {
        Direction outward = switch (state.getValue(ButtonBlock.FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> state.getValue(ButtonBlock.FACING);
        };
        return face == outward && new AABB(head, head).inflate(PotPhysicsState.HEAD).intersects(outline);
    }

    static int power(float impact) {
        return 1 + Math.round(14 * Math.clamp((impact - PotEntity.STRIKE) / (40 - PotEntity.STRIKE), 0, 1));
    }
}
