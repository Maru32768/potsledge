package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.PotSyncQueue;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

public final class PotEntity extends Entity {
    public static Consumer<PotEntity> clientDriverTick = pot -> {
    };
    public static DriverSound driverSound = (x, y, z, sound, volume, pitch) -> {
    };
    // The weakest blows, in blocks per second, that make a sound, and the fewest ticks between two of a kind.
    public static final float STRIKE = PacketValidation.STRIKE_THRESHOLD, SCRAPE = 5, LANDING = 5;
    public static final int STRIKE_GAP = 1, SCRAPE_GAP = 4, LANDING_GAP = 2;
    static final double SEAT_Y = -.18;

    private static final EntityDataAccessor<Float> YAW = field();
    private static final EntityDataAccessor<Float> ANGLE = field();
    private static final EntityDataAccessor<Float> LENGTH = field();
    private static final EntityDataAccessor<Float> TARGET_U = field();
    private static final EntityDataAccessor<Float> TARGET_V = field();
    private static final EntityDataAccessor<Integer> SHAKE = SynchedEntityData.defineId(PotEntity.class,
                                                                                        EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> GENERATION = SynchedEntityData.defineId(PotEntity.class,
                                                                                             EntityDataSerializers.INT);

    @FunctionalInterface
    public interface DriverSound {
        void play(double x, double y, double z, SoundEvent sound, float volume, float pitch);
    }

    private final PotSyncQueue syncQueue = new PotSyncQueue();
    private final LeverCollision.Takeoff takeoff = new LeverCollision.Takeoff();
    private float previousAngle, renderAngle, previousLength = 1, renderLength = 1, previousTilt, renderTilt;
    private long lastStrike = -100, lastScrape = -100, lastLanding = -100;
    private Vec3 destination = Vec3.ZERO;
    private int lerpSteps;
    private @Nullable State prediction;
    private PotDecoration decoration = PotDecoration.UNDECORATED;

    public PotEntity(EntityType<? extends PotEntity> type, Level level) {
        super(type, level);
    }

    private static EntityDataAccessor<Float> field() {
        return SynchedEntityData.defineId(PotEntity.class, EntityDataSerializers.FLOAT);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(YAW, 0f)
               .define(ANGLE, 0f)
               .define(LENGTH, 1f)
               .define(TARGET_U, 1f)
               .define(TARGET_V, 0f)
               .define(SHAKE, 0)
               .define(GENERATION, 0);
    }

    public void setPlane(float yaw) {
        entityData.set(YAW, yaw);
    }

    public float planeYaw() {
        return prediction == null ? entityData.get(YAW) : prediction.yaw();
    }

    public float angle() {
        return prediction == null ? entityData.get(ANGLE) : prediction.angle();
    }

    public float length() {
        return prediction == null ? entityData.get(LENGTH) : prediction.length();
    }

    // The lean rides on the entity's own pitch: every copy of the mod already receives that, and an older
    // one ignores it, where a new synced field would break its connection.
    public float tilt() {
        return prediction == null ? PacketValidation.tiltOf(getXRot()) : prediction.tilt();
    }

    // The hammer's pivot above a pot standing at base, which a leaning pot carries to one side.
    public Vec3 shoulder(Vec3 base, float tilt) {
        double side = PotPhysicsState.shoulderSide(tilt), yaw = Math.toRadians(planeYaw());
        return base.add(side * Math.cos(yaw), PotPhysicsState.SHOULDER, side * Math.sin(yaw));
    }

    public int shake() {
        return entityData.get(SHAKE);
    }

    public int generation() {
        return entityData.get(GENERATION);
    }

    public void snapRenderPose() {
        previousAngle = renderAngle = angle();
        previousLength = renderLength = length();
        previousTilt = renderTilt = tilt();
    }

    public float angle(float partial) {
        return previousAngle + partial * (float) Math.IEEEremainder(renderAngle - previousAngle, Math.PI * 2);
    }

    public float length(float partial) {
        return Mth.lerp(partial, previousLength, renderLength);
    }

    public float tilt(float partial) {
        return Mth.lerp(partial, previousTilt, renderTilt);
    }

    public State snapshot() {
        float clampedLen = Mth.clamp(length(),
                                     (float) dev.marulabs.potsledge.physics.PotPhysicsState.MIN,
                                     (float) dev.marulabs.potsledge.physics.PotPhysicsState.MAX);
        float clampedAng = Mth.clamp(angle(), -(float) Math.PI, (float) Math.PI);
        return new State(getX(),
                         getY(),
                         getZ(),
                         planeYaw(),
                         clampedAng,
                         clampedLen,
                         entityData.get(TARGET_U),
                         entityData.get(TARGET_V),
                         0,
                         0,
                         0,
                         0,
                         tilt());
    }

    void setDecoration(PotDecoration decoration) {
        this.decoration = decoration;
    }

    public PotDecoration decoration() {
        return decoration;
    }

    // The decoration never changes while placed. Older clients already ignore the spawn packet's data field.
    @Override
    public ClientboundAddEntityPacket getAddEntityPacket(ServerEntity tracker) {
        return new ClientboundAddEntityPacket(this, tracker, decoration.packed());
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        decoration = PotDecoration.unpack(packet.getData());
    }

    @Override
    public ItemStack getPickResult() {
        return decoration.applyTo(new ItemStack(PotSledge.POT_ITEM));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("PlaneYaw", planeYaw());
        decoration.write(tag);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        decoration = PotDecoration.read(tag);
        setPlane((float) dev.marulabs.potsledge.physics.PotPhysicsState.normalizeYaw(tag.getFloat("PlaneYaw")));
        // A pot saved while someone rode it leaning would otherwise stand empty at that lean.
        setXRot(0);
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean canBeCollidedWith() {
        return !isRemoved();
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return !isVehicle() && passenger instanceof Player;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (isVehicle() || player.isSecondaryUseActive()) {
            return InteractionResult.PASS;
        }
        if (!level().isClientSide && !player.startRiding(this)) {
            return InteractionResult.FAIL;
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        prediction = null;
        if (!level().isClientSide) {
            setXRot(0);
            syncQueue.reset();
            takeoff.reset();
            entityData.set(GENERATION, syncQueue.generation());
        }
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        move.accept(passenger, getX(), getY() + SEAT_Y, getZ());
        // Facing the plane's normal turns the rider towards the side camera.
        float yaw = planeYaw();
        passenger.setYRot(yaw);
        passenger.setYBodyRot(yaw);
        passenger.setYHeadRot(yaw);
        passenger.setXRot(0);
        passenger.fallDistance = 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isVehicle() || isInvulnerableTo(source) || isRemoved()) {
            return false;
        }
        if (!level().isClientSide) {
            boolean creative = source.getEntity() instanceof Player p && p.getAbilities().instabuild;
            if (shake() > 0 || creative || amount >= 6) {
                if (!creative) {
                    spawnAtLocation(getPickResult());
                }
                discard();
            } else {
                entityData.set(SHAKE, 20);
            }
        }
        return true;
    }

    private boolean localDriver() {
        return getFirstPassenger() instanceof Player player && player.isLocalPlayer();
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (!localDriver()) {
            destination = new Vec3(x, y, z);
            lerpSteps = Math.max(1, steps);
            setXRot(pitch);
        }
    }

    public void predict(State state) {
        prediction = state;
        lerpSteps = 0;
        setPos(state.x(), state.y(), state.z());
    }

    public void applyClientFramePose(State state, Entity rider) {
        predict(state);
        setOldPosAndRot();
        snapRenderPose();
        if (rider != null && rider.getVehicle() == this) {
            positionRider(rider);
            rider.setOldPosAndRot();
            if (rider instanceof LivingEntity living) {
                living.yBodyRotO = living.yBodyRot;
                living.yHeadRotO = living.yHeadRot;
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (localDriver()) {
                clientDriverTick.accept(this);
                return;
            }
            previousAngle = renderAngle;
            previousLength = renderLength;
            previousTilt = renderTilt;
            if (lerpSteps > 0) {
                setPos(position().lerp(destination, 1.0 / lerpSteps--));
            }
            renderAngle = angle();
            renderLength = length();
            renderTilt = tilt();
            if (tickCount <= 1) {
                snapRenderPose();
            }
            return;
        }
        if (shake() > 0) {
            entityData.set(SHAKE, shake() - 1);
        }
        if (getFirstPassenger() instanceof ServerPlayer player) {
            setDeltaMovement(Vec3.ZERO);
            syncQueue.drainTick(next -> simulate(player, next), gen -> sendCorrection(player, gen));
        } else {
            tickEmpty();
        }
    }

    private void tickEmpty() {
        if (!isNoGravity()) {
            setDeltaMovement(getDeltaMovement().add(0, -.04, 0));
        }
        var motion = getDeltaMovement();
        var support = motion.y < 0 ? SwitchSupport.below(level(), level()::isLoaded, position(), -motion.y) : null;
        if (support != null) {
            motion = motion.with(Direction.Axis.Y, support.height() - getY());
        }
        move(MoverType.SELF, motion);
        if (support != null && Math.abs(getY() - support.height()) < 1e-6) {
            setOnGround(true);
        }
        setDeltaMovement(getDeltaMovement().multiply(.9, onGround() ? 0 : .98, .9));
    }

    public void accept(ServerPlayer player, int generation, State state) {
        if (player == getFirstPassenger()) {
            syncQueue.accept(generation, state, gen -> sendCorrection(player, gen));
        }
    }

    private void sendCorrection(ServerPlayer player, int gen) {
        takeoff.reset();
        entityData.set(GENERATION, gen);
        ServerPlayNetworking.send(player,
                                  new PotCorrection(new PotStateSyncC2SPayload(getId(),
                                                                               gen,
                                                                               snapshot(),
                                                                               PotStateSyncC2SPayload.Layout.PLAIN)));
    }

    private double nearbyTravel(State state) {
        var path = getBoundingBox().expandTowards(0, PotPhysicsState.TORSO_TOP - PotPhysicsState.HEIGHT, 0)
                                   .expandTowards(state.x() - getX(), state.y() - getY(), state.z() - getZ())
                                   .inflate(.01);
        double travel = 0;
        for (var motion : CourseMotionEntity.nearby(level(), path)) {
            travel = Math.max(travel, motion.maximumTickTravel());
        }
        return travel;
    }

    private boolean simulate(ServerPlayer player, State state) {
        if (!PacketValidation.valid(state,
                                    player == getFirstPassenger(),
                                    getX(),
                                    getY(),
                                    getZ(),
                                    planeYaw(),
                                    () -> nearbyTravel(state))) {
            return false;
        }
        var strike = state.strike();
        var hit = state.impact() >= STRIKE && strike != null && strike.matchesPose(planeYaw(), state)
                ? HammerStrike.resolve(this,
                                       player,
                                       state,
                                       HammerStrike.origin(position(), tilt(), state, player.getEyeHeight()))
                : null;
        // A predicted break may already have let the pot enter that one cell later in the same tick.
        var breaking = hit == null ? null : hit.breakingPlatform(player.serverLevel(), state.impact());
        if (!clearPath(state, breaking == null ? null : breaking.getBlockPos())) {
            return false;
        }
        var support = takeoff.advance(level(), level()::isLoaded, position(), state);
        if (support != null && !player.isSpectator()) {
            var seat = new HammerStrike.Origin(shoulder(position(), tilt()),
                                               position().add(0, SEAT_Y + player.getEyeHeight(), 0));
            if (HammerStrike.allowed(player, player.serverLevel(), seat, support.pos())) {
                LeverCollision.pull(player.serverLevel(), support.pos(), support.block());
            }
        }
        setPos(state.x(), state.y(), state.z());
        setPlane(state.yaw());
        entityData.set(ANGLE, state.angle());
        entityData.set(LENGTH, state.length());
        entityData.set(TARGET_U, state.targetU());
        entityData.set(TARGET_V, state.targetV());
        setXRot(PacketValidation.pitchOf(state.tilt()));
        effects(player, state, hit);
        return true;
    }

    private boolean clearPath(State state, @Nullable BlockPos breaking) {
        Vec3 start = position();
        Vec3 end = new Vec3(state.x(), state.y(), state.z());
        if (bodyBlocked(getBoundingBox().move(end.subtract(start)), .025, breaking)) {
            return false;
        }
        if (segmentClear(start, end, breaking)) {
            return true;
        }
        Vec3 midVerticalFirst = new Vec3(start.x, end.y, start.z);
        if (segmentClear(start, midVerticalFirst, breaking) && segmentClear(midVerticalFirst, end, breaking)) {
            return true;
        }
        Vec3 midHorizontalFirst = new Vec3(end.x, start.y, end.z);
        return segmentClear(start, midHorizontalFirst, breaking) && segmentClear(midHorizontalFirst, end, breaking);
    }

    private boolean segmentClear(Vec3 from, Vec3 to, @Nullable BlockPos breaking) {
        Vec3 baseShift = from.subtract(position());
        Vec3 delta = to.subtract(from);
        // Step at most 0.10 blocks so a deflated torso (~0.12 wide) cannot jump over 0.125-thick panes or bars.
        int steps = Math.max(1, (int) Math.ceil(delta.length() / .10));
        var fromBox = getBoundingBox().move(baseShift);
        for (int i = 1; i <= steps; i++) {
            if (bodyBlocked(fromBox.move(delta.scale((double) i / steps)), .12, breaking)) {
                return false;
            }
        }
        return true;
    }

    boolean bodyBlocked(AABB pot, double inset) {
        return bodyBlocked(pot, inset, null);
    }

    // The torso's square stays inside the client's torso slab at any plane yaw, so legal moves are never refused.
    private boolean bodyBlocked(AABB pot, double inset, @Nullable BlockPos breaking) {
        // Insetting both boxes independently would open a 2 * inset gap at the rim.
        var base = pot.deflate(inset);
        double half = PotPhysicsState.TORSO_WIDTH * .5 / Math.sqrt(2) - inset;
        double cx = (pot.minX + pot.maxX) * .5, cz = (pot.minZ + pot.maxZ) * .5;
        var torso = new AABB(cx
                - half, base.maxY, cz - half, cx + half, pot.minY + PotPhysicsState.TORSO_TOP - inset, cz + half);
        return boxBlocked(base, breaking) || boxBlocked(torso, breaking);
    }

    private boolean boxBlocked(AABB box, @Nullable BlockPos breaking) {
        if (!level().getWorldBorder()
                    .isWithinBounds(box)) {
            return true;
        }
        if (!isVehicle() && breaking == null) {
            return level().getBlockCollisions(this, box)
                          .iterator()
                          .hasNext();
        }
        // The rider sampled the moving deck at another tick. A cleated belt's vanilla shape
        // contains only its stationary shell, which must still block the path.
        var collisions = new BlockCollisions<>(level(),
                                               this,
                                               box,
                                               false,
                                               (pos, shape) -> !pos.equals(breaking) && !(level().getBlockState(pos)
                                                                                                 .getBlock() instanceof MovingPlatformBlock));
        while (collisions.hasNext()) {
            if (collisions.next()) {
                return true;
            }
        }
        return false;
    }

    record HeadEffects(boolean applyStrike, boolean playHeadEffect, long nextLastStrike, long nextLastScrape) {
    }

    static HeadEffects resolveHeadEffects(State state,
                                          boolean hasHit,
                                          int tickCount,
                                          long lastStrike,
                                          long lastScrape) {
        boolean strike = state.impact() >= STRIKE;
        boolean applyStrike = strike && hasHit;
        if (strike) {
            if (tickCount - lastStrike >= STRIKE_GAP) {
                return new HeadEffects(applyStrike, true, tickCount, lastScrape);
            }
            return new HeadEffects(applyStrike, false, lastStrike, lastScrape);
        }
        if (state.scrape() >= SCRAPE && tickCount - lastScrape >= SCRAPE_GAP) {
            return new HeadEffects(false, true, lastStrike, tickCount);
        }
        return new HeadEffects(false, false, lastStrike, lastScrape);
    }

    private void effects(ServerPlayer driver, State state, @Nullable HammerStrike hit) {
        HeadEffects resolved = resolveHeadEffects(state, hit != null, tickCount, lastStrike, lastScrape);
        if (resolved.applyStrike() && hit != null) {
            hit.activate(driver, state);
        }
        lastStrike = resolved.nextLastStrike();
        lastScrape = resolved.nextLastScrape();
        if (resolved.playHeadEffect()) {
            double reach = PotPhysicsState.shoulderSide(state.tilt()) + length() * Math.cos(angle());
            double yaw = Math.toRadians(planeYaw());
            headEffect(driver,
                       getX() + reach * Math.cos(yaw),
                       getY() + PotPhysicsState.SHOULDER + length() * Math.sin(angle()),
                       getZ() + reach * Math.sin(yaw),
                       state.impact(),
                       state.block());
        }
        if (state.potSpeed() >= LANDING && tickCount - lastLanding >= LANDING_GAP) {
            lastLanding = tickCount;
            landingEffect(driver, getX(), getY(), getZ(), state.potSpeed());
        }
    }

    // Everyone near hears and sees these but the driver: the server leaves the driver out, and the driver's
    // client plays them itself the moment its own physics reports the blow. Below STRIKE it is a scrape.
    public void headEffect(Player driver, double x, double y, double z, float impact, int block) {
        boolean strike = impact >= STRIKE;
        var sound = Block.stateById(block)
                         .getSoundType();
        float volume = (sound.getVolume() + 1) * (strike ? Math.min(impact / 40, 1) * .5f : .125f);
        sound(driver,
              x,
              y,
              z,
              strike ? sound.getBreakSound() : sound.getHitSound(),
              volume,
              sound.getPitch() * (strike ? .8f : .5f));
        particles(driver, ParticleTypes.ELECTRIC_SPARK, x, y, z, strike ? 6 : 2, .08, .03);
    }

    // (x, y, z) is the bottom of the pot; the water leaves through its mouth.
    public void landingEffect(Player driver, double x, double y, double z, float speed) {
        y += PotPhysicsState.HEIGHT;
        sound(driver,
              x,
              y,
              z,
              SoundEvents.DECORATED_POT_HIT,
              Mth.clamp(speed / 15, .2f, 1),
              .9f + random.nextFloat() * .2f);
        particles(driver, ParticleTypes.SPLASH, x, y, z, Mth.clamp(Math.round(speed * 1.5f), 4, 40), .15, .1);
    }

    private void sound(Player driver, double x, double y, double z, SoundEvent sound, float volume, float pitch) {
        if (level().isClientSide) {
            driverSound.play(x, y, z, sound, volume, pitch);
        } else {
            level().playSound(driver, x, y, z, sound, SoundSource.PLAYERS, volume, pitch);
        }
    }

    // Spreads them as the server's particle packet does, so both sides look alike.
    private void particles(Player driver,
                           ParticleOptions type,
                           double x,
                           double y,
                           double z,
                           int count,
                           double spread,
                           double speed) {
        if (level() instanceof ServerLevel server) {
            for (ServerPlayer viewer : server.players()) {
                if (viewer != driver) {
                    server.sendParticles(viewer, type, false, x, y, z, count, spread, spread, spread, speed);
                }
            }
            return;
        }
        for (int i = 0; i < count; i++) {
            level().addParticle(type,
                                x + random.nextGaussian() * spread,
                                y + random.nextGaussian() * spread,
                                z + random.nextGaussian() * spread,
                                random.nextGaussian() * speed,
                                random.nextGaussian() * speed,
                                random.nextGaussian() * speed);
        }
    }
}
