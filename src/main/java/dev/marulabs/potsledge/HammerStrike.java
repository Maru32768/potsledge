package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.HeadContact;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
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
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Predicate;

record HammerStrike(BlockPos pos, BlockState block, Direction face, AABB localBox) {
    private static final double CONTACT_TOLERANCE = .025;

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
        double side = PotPhysicsState.shoulderSide(tilt + t * (end.tilt() - tilt));
        var plane = new PlaneBasis(strike.yaw());
        return new Origin(base.add(side * plane.ux(), PotPhysicsState.SHOULDER, side * plane.uz()),
                          base.add(0, PotEntity.SEAT_Y + eyeHeight, 0));
    }

    static @Nullable HammerStrike resolve(PotEntity pot, ServerPlayer driver, State state, Origin origin) {
        Strike strike = state.strike();
        if (strike == null || driver.isSpectator()) {
            return null;
        }
        var plane = new PlaneBasis(strike.yaw());
        if (!reachable(origin.shoulder, plane, strike)) {
            return null;
        }
        Vec3 head = new Vec3(strike.x(), strike.y(), strike.z());
        ServerLevel level = driver.serverLevel();
        var context = CollisionContext.of(pot);
        var hit = find(level, level::isLoaded, context, plane, head, state.block());
        if (hit == null) {
            return null;
        }
        if (!allowed(driver, level, origin, hit.pos) || !unobstructed(level, origin.shoulder, head, context)) {
            // A rejected blow can leave the rider's pose valid, so no pot correction follows.
            if (CrumblingPlatformBlock.breaks(hit.block, state.impact())
                    && level.getBlockEntity(hit.pos) instanceof CrumblingPlatformEntity platform) {
                driver.connection.send(platform.getUpdatePacket());
            }
            return null;
        }
        return hit;
    }

    static boolean unobstructed(BlockGetter level, Vec3 shoulder, Vec3 head, CollisionContext context) {
        // The ray ends at the head's centre. Even the struck block can hide a button on its far face.
        var ray = new ClipContext(shoulder, head, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context) {
            @Override
            public VoxelShape getBlockShape(BlockState state, BlockGetter blocks, BlockPos pos) {
                // A deck sampled at another tick must not veto a predicted break on the rider's path.
                return state.getBlock() instanceof MovingPlatformBlock ? Shapes.empty()
                        : super.getBlockShape(state, blocks, pos);
            }
        };
        return level.clip(ray)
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

    static boolean allowed(ServerPlayer driver, ServerLevel level, Origin origin, BlockPos pos) {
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
            if (state.isAir() || state.getBlock() instanceof MovingPlatformBlock) {
                continue;
            }
            if (state.getBlock() instanceof RampBlock ramp) {
                // The inscribed vanilla steps leave gaps larger than the strike tolerance.
                // They must not redirect an inclined hit to a neighbouring switch.
                if (Block.getId(state) == blockId) {
                    var face = rampContact(ramp.profile(state), pos, plane, head);
                    if (face != null) {
                        return new HammerStrike(pos.immutable(), state, face, new AABB(BlockPos.ZERO));
                    }
                }
                continue;
            }
            for (var local : LevelCollisionAdapter.boxes(level, pos, state, context)) {
                var box = local.move(pos);
                Direction face = contact(plane, head, box);
                if (face == null) {
                    continue;
                }
                double surface = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(face.getAxis())
                        : box.min(face.getAxis());
                var contact = new Contact(new HammerStrike(pos.immutable(), state, face, local),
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

    static @Nullable Direction rampContact(RampProfile profile, BlockPos pos, PlaneBasis plane, Vec3 head) {
        var faces = new ArrayList<HeadContact>(3);
        profile.slice(pos,
                      plane,
                      head.x,
                      head.z,
                      Surface.BASE,
                      0,
                      (whole, cut) -> faces.add(cut.headContact(0, head.y)));
        HeadContact closest = null;
        for (var face : faces) {
            if (closest == null || face.gap() < closest.gap()) {
                closest = face;
            }
        }
        return closest == null || Math.abs(closest.gap()) > CONTACT_TOLERANCE ? null
                : Direction.getNearest(plane.ux() * closest.nx(), closest.ny(), plane.uz() * closest.nx());
    }

    static @Nullable Direction contact(PlaneBasis plane, Vec3 head, AABB box) {
        var chord = plane.chord(box.minX
                - head.x, box.maxX - head.x, box.minZ - head.z, box.maxZ - head.z, PotPhysicsState.WIDTH / 2);
        if (chord == null) {
            return null;
        }
        var slice = chord.box(box.minY - head.y, box.maxY - head.y, PotPhysicsState.WIDTH / 2, 0, 0, 0);
        double u = Math.max(slice.left(), -slice.right()), v = Math.max(slice.bottom(), -slice.top());
        if (Math.abs(Math.max(u, v) - PotPhysicsState.HEAD) > CONTACT_TOLERANCE) {
            return null;
        }
        if (v >= u) {
            return slice.top() < 0 ? Direction.UP : Direction.DOWN;
        }
        // The end of the chord on the head's side is on the face that the plane entered, even on an
        // off-centre block.
        double edge = slice.left() > 0 ? chord.enter() : chord.exit();
        double x = head.x + edge * plane.ux(), z = head.z + edge * plane.uz();
        return Direction.getNearest(x - Math.clamp(x, box.minX, box.maxX), 0, z - Math.clamp(z, box.minZ, box.maxZ));
    }

    boolean canFlipLever() {
        return LeverCollision.isHandle(block, localBox) && LeverCollision.canFlipFrom(block, face);
    }

    @Nullable
    CrumblingPlatformEntity breakingPlatform(ServerLevel level, float impact) {
        return CrumblingPlatformBlock.breaks(block, impact)
                && level.getBlockEntity(pos) instanceof CrumblingPlatformEntity platform && !platform.collapsed()
                        ? platform : null;
    }

    void activate(ServerPlayer driver, State state) {
        var level = driver.serverLevel();
        if (level.getBlockState(pos) != block) {
            return;
        }
        var strike = Objects.requireNonNull(state.strike());
        var head = new Vec3(strike.x(), strike.y(), strike.z());
        float impact = state.impact();
        if (block.is(Blocks.LEVER)) {
            if (canFlipLever()) {
                LeverCollision.pull(level, pos, block);
            }
            return;
        }
        if (block.getBlock() instanceof ButtonBlock button) {
            if (block.is(BlockTags.BUTTONS) && canPressButton(head)) {
                button.press(block, level, pos, null);
            }
            return;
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
            var platform = breakingPlatform(level, impact);
            if (platform != null) {
                platform.collapse(level);
            }
            if (block.is(Blocks.TARGET) && !level.getBlockTicks()
                                                 .hasScheduledTick(pos, Blocks.TARGET)) {
                level.setBlock(pos, block.setValue(BlockStateProperties.POWER, power(impact)), Block.UPDATE_ALL);
                level.scheduleTick(pos, Blocks.TARGET, 8);
            }
            level.gameEvent(GameEvent.HIT_GROUND, pos, GameEvent.Context.of(driver, block));
        }
    }

    boolean canPressButton(Vec3 head) {
        if (!(block.getBlock() instanceof ButtonBlock) || block.getValue(ButtonBlock.POWERED)) {
            return false;
        }
        Direction outward = switch (block.getValue(BlockStateProperties.ATTACH_FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> block.getValue(BlockStateProperties.HORIZONTAL_FACING);
        };
        // The terrain slice spans the pot's width, but only the narrower head can depress the button.
        return face == outward && new AABB(head, head).inflate(PotPhysicsState.HEAD + CONTACT_TOLERANCE)
                                                      .intersects(localBox.move(pos));
    }

    static int power(float impact) {
        return 1 + Math.round(14 * Math.clamp((impact - PotEntity.STRIKE) / (40 - PotEntity.STRIKE), 0, 1));
    }
}
