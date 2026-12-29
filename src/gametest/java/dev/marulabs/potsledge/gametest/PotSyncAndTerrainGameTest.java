package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;

public final class PotSyncAndTerrainGameTest implements FabricGameTest {
    private static void buildCourse(GameTestHelper helper) {
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        helper.setBlock(new BlockPos(4, 1, 3), Blocks.STONE_STAIRS);
        helper.setBlock(new BlockPos(5, 1, 3), Blocks.STONE_SLAB);
        helper.setBlock(new BlockPos(6, 1, 3), Blocks.OAK_FENCE);
        helper.setBlock(new BlockPos(6, 1, 4), Blocks.OAK_FENCE);
        helper.setBlock(new BlockPos(2, 2, 5), Blocks.GLASS_PANE);
    }

    @GameTest(template = EMPTY_STRUCTURE, rotationSteps = 0, timeoutTicks = 120)
    public void potDriveMatchesServerPathValidationYaw0(GameTestHelper helper) {
        runCouplingScenario(helper, 0f);
    }

    @GameTest(template = EMPTY_STRUCTURE, rotationSteps = 1, timeoutTicks = 120)
    public void potDriveMatchesServerPathValidationYaw90(GameTestHelper helper) {
        runCouplingScenario(helper, 90f);
    }

    @GameTest(template = EMPTY_STRUCTURE, rotationSteps = 2, timeoutTicks = 120)
    public void potDriveMatchesServerPathValidationYaw180(GameTestHelper helper) {
        runCouplingScenario(helper, 180f);
    }

    @GameTest(template = EMPTY_STRUCTURE, rotationSteps = 3, timeoutTicks = 120)
    public void potDriveMatchesServerPathValidationYawNeg90(GameTestHelper helper) {
        runCouplingScenario(helper, -90f);
    }

    private static void runCouplingScenario(GameTestHelper helper, float yaw) {
        buildCourse(helper);
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(2.5, 1.0, 3.5));
        pot.setPlane(yaw);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");

        var adapter = new LevelCollisionAdapter(helper.getLevel(), pot, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        var state = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), yaw);
        state.setHeadOffset(.2, PotPhysicsState.HEAD - PotPhysicsState.SHOULDER);
        state.aim(state.headRelU(), state.headRelV());
        var drive = new PotDrive(state);
        int startGen = pot.generation();
        int[] syncCount = {0};
        Vec3[] lastSynced = {pot.position()};

        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State synced) {
                pot.accept(player, pot.generation(), synced);
                pot.tick();
                helper.assertValueEqual(pot.generation(),
                                        startGen,
                                        "Legal PotDrive move rejected at tick " + syncCount[0] + " yaw=" + yaw);
                lastSynced[0] = new Vec3(synced.x(), synced.y(), synced.z());
                syncCount[0]++;
            }
        };

        for (int tick = 0; tick < 41; tick++) {
            double du = tick < 10 ? 180 : tick < 20 ? -240 : 120;
            double dv = tick % 10 < 5 ? -220 : 160;
            drive.addMouse(du, dv);
            drive.advance(.05, true, 0, adapter, PhysicsParams.DEFAULT, events);
        }
        helper.assertValueEqual(syncCount[0], 41, "Every whole tick should send one state");
        helper.assertTrue(pot.position()
                             .distanceTo(lastSynced[0]) < 1e-4,
                          "Pot position drifted from last synced PotDrive state");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void slimeLandingAndReboundAreAcceptedByTheServer(GameTestHelper helper) {
        var floor = new BlockPos(3, 1, 3);
        helper.setBlock(floor, Blocks.SLIME_BLOCK);
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 5, 3.5));
        pot.setPlane(0);
        helper.assertTrue(player.startRiding(pot, true), "unable to mount");
        double top = helper.absolutePos(floor)
                           .getY()
                + 1;
        int generation = pot.generation();
        var state = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        state.setHeadOffset(1.5, 0);
        state.aim(1.5, 0);
        var drive = new PotDrive(state);
        var world = new LevelCollisionAdapter(helper.getLevel(), pot, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State synced) {
                pot.accept(player, generation, synced);
                pot.tick();
                helper.assertValueEqual(pot.generation(), generation, "server rejected rebound");
                helper.assertValueEqual(pot.getY(), synced.y(), "rebound drift");
            }
        };
        boolean landed = false, rebounded = false;
        for (int tick = 0; tick < 32; tick++) {
            drive.advance(.05, true, 0, world.forFrame(), PhysicsParams.DEFAULT, events);
            helper.assertTrue(pot.getY() >= top - 1e-7, "pot tunneled into slime");
            landed |= pot.getY() < top + .25;
            rebounded |= landed && pot.getY() > top + .4;
        }
        helper.assertTrue(rebounded, "missing rebound after live slime landing");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void torsoJumpAcrossThinGlassPaneIsRejected(GameTestHelper helper) {
        for (int x = 0; x <= 6; x++) {
            helper.setBlock(new BlockPos(x, 0, 3), Blocks.STONE);
        }
        // Glass pane strictly at torso height (y=2; pot base sits at y=1, torso is [1.85, 2.61]).
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.GLASS_PANE);
        helper.setBlock(new BlockPos(3, 2, 2), Blocks.GLASS_PANE);
        helper.setBlock(new BlockPos(3, 2, 4), Blocks.GLASS_PANE);

        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(2.5, 1.0, 3.5));
        pot.setPlane(0f);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");

        int genBefore = pot.generation();
        double startX = pot.getX();
        var jump = new State(startX + 2.0, pot.getY(), pot.getZ(), 0f, 0f, 1f, 1f, 0f, 0f, 0f);
        helper.assertTrue(PacketValidation.valid(jump, true, startX, pot.getY(), pot.getZ(), 0f),
                          "Precondition: jump must pass PacketValidation.valid");
        pot.accept(player, pot.generation(), jump);
        pot.tick();
        helper.assertTrue(pot.generation() > genBefore, "Server must reject torso clip across glass pane");
        helper.assertTrue(Math.abs(pot.getX() - startX) < 1e-6, "Rejected jump must not move pot");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aTorsoCannotSkipThinBarsAtFullSpeedFromEightHeadings(GameTestHelper helper) {
        var centre = new BlockPos(3, 2, 3);
        helper.setBlock(centre, Blocks.IRON_BARS);
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 1, 3.5));
        var pivot = pot.position();
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");

        for (int yaw = -135; yaw <= 180; yaw += 45) {
            var axis = new Vec3(Math.cos(Math.toRadians(yaw)), 0, Math.sin(Math.toRadians(yaw)));
            for (double phase : new double[]{0, .025, .05, .075}) {
                var from = pivot.subtract(axis.scale(3 - phase));
                var to = from.add(axis.scale(6));
                pot.setPos(from);
                pot.setPlane(yaw);
                var jump = new State(to.x, to.y, to.z, yaw, 0, 1, 1, 0, 0, 0);
                String context = "yaw=" + yaw + " phase=" + phase;
                helper.assertTrue(PacketValidation.valid(jump, true, from.x, from.y, from.z, yaw), context);
                int generation = pot.generation();
                pot.accept(player, generation, jump);
                pot.tick();
                helper.assertTrue(pot.generation() == generation + 1, "No correction for " + context);
                helper.assertTrue(pot.position()
                                     .distanceTo(from) < 1e-6,
                                  "Moved through bars at " + context);
            }
        }

        helper.setBlock(centre, Blocks.AIR);
        var end = pot.position()
                     .add(-6, 0, 0);
        int generation = pot.generation();
        pot.accept(player, generation, new State(end.x, end.y, end.z, 180, 0, 1, 1, 0, 0, 0));
        pot.tick();
        helper.assertTrue(pot.generation() == generation && pot.position()
                                                               .distanceTo(end) < 1e-6,
                          "Removing the bars should open the path");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void thePotAndTorsoCannotStraddleAClosedTrapdoorInTransit(GameTestHelper helper) {
        var barrier = new BlockPos(3, 2, 3);
        helper.setBlock(barrier, Blocks.OAK_TRAPDOOR);
        var player = TestPlayers.spawn(helper);
        // The 3/16-block slab straddles the join at the rim, well clear of both ends of the move.
        var pot = helper.spawn(PotSledge.POT, new Vec3(2.5, 2 + 3.0 / 32 - PotPhysicsState.HEIGHT, 3.5));
        pot.setPlane(0);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");
        var start = pot.position();
        var end = start.add(2, 0, 0);
        var jump = new State(end.x, end.y, end.z, 0, 0, 1, 1, 0, 0, 0);
        int generation = pot.generation();
        pot.accept(player, generation, jump);
        pot.tick();
        helper.assertTrue(pot.generation() == generation + 1, "Passed through a trapdoor at the pot rim");
        helper.assertTrue(pot.position()
                             .distanceTo(start) < 1e-6,
                          "Rejected jump moved the pot");

        helper.setBlock(barrier, Blocks.AIR);
        pot.accept(player, pot.generation(), jump);
        pot.tick();
        helper.assertTrue(pot.position()
                             .distanceTo(end) < 1e-6,
                          "Removing the trapdoor should open the path");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void worldBorderRejectsOutOfBoundsMove(GameTestHelper helper) {
        var level = helper.getLevel();
        var border = level.getWorldBorder();
        double oldX = border.getCenterX();
        double oldZ = border.getCenterZ();
        double oldSize = border.getSize();
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 1.0, 3.5));
        pot.setPlane(0f);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");
        try {
            border.setCenter(pot.getX(), pot.getZ());
            border.setSize(4.0);
            int genBefore = pot.generation();
            var outside = new State(pot.getX() + 3.0, pot.getY(), pot.getZ(), 0f, 0f, 1f, 1f, 0f, 0f, 0f);
            pot.accept(player, pot.generation(), outside);
            pot.tick();
            helper.assertTrue(pot.generation() > genBefore, "World border must reject move outside bounds");
        } finally {
            border.setCenter(oldX, oldZ);
            border.setSize(oldSize);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aLeaningPotCannotSwingThroughBarsBetweenFrameSlices(GameTestHelper helper) {
        var bars = new BlockPos(5, 3, 3);
        helper.setBlock(bars, Blocks.IRON_BARS);
        var pot = helper.spawn(PotSledge.POT, new Vec3(1.5, 2.5, 3.5));
        var params = PhysicsParams.DEFAULT.with("tiltRighting", 1)
                                          .with("extendSpeed", 200);
        var adapter = new LevelCollisionAdapter(helper.getLevel(), pot, params, Surface.DEFAULTS);
        var state = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        state.tilt = -.6;
        state.tiltSpeed = 12;
        state.vu = 11;
        state.setHeadOffset(PotPhysicsState.MAX, 0);
        state.aim(2.75, 0);
        var fresh = state.copy();
        swingForOneFrame(fresh, adapter, params);
        swingForOneFrame(state, adapter.forFrame(), params);

        double face = helper.absolutePos(bars)
                            .getX()
                + 7.0 / 16 - pot.getX();
        helper.assertTrue(Math.abs(fresh.headU() + PotPhysicsState.HEAD - face) < 1e-6,
                          "The uncached swing should hit the near face of the bars");
        helper.assertTrue(Math.abs(state.headU() - fresh.headU()) < 1e-7,
                          "Reusing terrain during a lean moved the head from " + fresh.headU() + " to "
                                  + state.headU());
        helper.succeed();
    }

    private static void swingForOneFrame(PotPhysicsState state, CollisionWorld world, PhysicsParams params) {
        var drive = new PotDrive(state);
        drive.addMouse(2000, 0);
        drive.advance(.1, true, 0, world, params, new PotDrive.Events() {
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void levelCollisionAdapterResolvesConnectedShapesAndIceSurfaces(GameTestHelper helper) {
        var level = helper.getLevel();
        var fencePos = new BlockPos(3, 1, 3);
        // Place neighbor along +X so it lies inside the yaw=0 physics plane slab.
        var neighborPos = new BlockPos(4, 1, 3);
        helper.setBlock(fencePos, Blocks.OAK_FENCE);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 2.0, 3.5));
        var adapter = new LevelCollisionAdapter(level, pot, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        var state = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        double armY = helper.absolutePos(fencePos)
                            .getY()
                + .5;
        var isolated = adapter.slice(state);
        helper.assertFalse(isolated.stream()
                                   .anyMatch(b -> b.left() <= .35 && b.right() >= .35 && b.bottom() <= armY
                                           && b.top() >= armY),
                           "Isolated fence should not span the gap between posts");
        helper.setBlock(neighborPos, Blocks.OAK_FENCE);
        var frame = adapter.forFrame();
        var connected = frame.slice(state);
        helper.assertTrue(connected.size() > isolated.size(),
                          "Connected fence should add collision boxes: " + isolated.size() + " -> " + connected.size());
        helper.assertTrue(connected.stream()
                                   .anyMatch(b -> b.left() <= .35
                                           && b.right() >= .35 && b.bottom() <= armY && b.top() >= armY)
                && connected.stream()
                            .anyMatch(b -> b.left() <= .65 && b.right() >= .65 && b.bottom() <= armY
                                    && b.top() >= armY),
                          "Connected fence should add connecting arm boxes across x=3.625..4.375");
        state.rotateDegrees(90);
        var turned = frame.slice(state);
        helper.assertTrue(!turned.equals(connected) && turned.equals(adapter.slice(state)),
                          "A turn in place must reslice the fence along the new movement plane");

        var slippery = Surface.slipperyFallback(PhysicsParams.DEFAULT, Surface.DEFAULTS);
        double ice = LevelCollisionAdapter.surfaceOf(Blocks.ICE, PhysicsParams.DEFAULT, slippery, Surface.DEFAULTS)
                                          .friction();
        double packed = LevelCollisionAdapter.surfaceOf(Blocks.PACKED_ICE,
                                                        PhysicsParams.DEFAULT,
                                                        slippery,
                                                        Surface.DEFAULTS)
                                             .friction();
        double blue = LevelCollisionAdapter.surfaceOf(Blocks.BLUE_ICE,
                                                      PhysicsParams.DEFAULT,
                                                      slippery,
                                                      Surface.DEFAULTS)
                                           .friction();
        helper.assertTrue(ice > packed && packed > blue,
                          "Expected ice > packed > blue friction, got " + ice + ", " + packed + ", " + blue);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void worldRulesFileIsCreatedOnServerStart(GameTestHelper helper) {
        var worldFile = helper.getLevel()
                              .getServer()
                              .getWorldPath(LevelResource.ROOT)
                              .resolve("potsledge.json");
        helper.assertTrue(Files.exists(worldFile), "Expected potsledge.json at " + worldFile);
        helper.succeed();
    }
}
