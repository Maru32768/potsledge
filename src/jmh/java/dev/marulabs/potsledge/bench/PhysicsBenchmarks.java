package dev.marulabs.potsledge.bench;

import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import java.util.List;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class PhysicsBenchmarks {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private List<Box> flatTerrain;
    private List<Box> cornerTerrain;
    private List<Box> hangingTerrain;
    private PotPhysicsState flatState;
    private PotPhysicsState cornerState;
    private PotPhysicsState hangingState;
    private PlaneBasis plane;
    private BlockState stone;
    private BlockState stairs;

    @Setup(Level.Trial)
    public void setupTrial() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        flatTerrain = List.of(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1));
        cornerTerrain = List.of(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1),
                                new Box(1.2, 0, 3.2, 2.0, P.stoneFriction(), P.gripSpeed(), 2),
                                new Box(-3.0, 0, -1.2, 1.5, .02, 2.0, 3),
                                new Box(0.5, 2.0, 2.5, 3.0, P.stoneFriction(), P.gripSpeed(), 4));
        hangingTerrain = List.of(new Box(1.0, 2.0, 4.0, 3.0, P.stoneFriction(), P.gripSpeed(), 1));
        plane = new PlaneBasis(30);
        stone = Blocks.STONE.defaultBlockState();
        stairs = Blocks.STONE_STAIRS.defaultBlockState();
    }

    @Setup(Level.Invocation)
    public void setupInvocation() {
        flatState = new PotPhysicsState(0, 0, 0, 0);
        flatState.setHeadOffset(.2, PotPhysicsState.HEAD - PotPhysicsState.SHOULDER);
        flatState.aim(flatState.headRelU(), flatState.headRelV());

        cornerState = new PotPhysicsState(0, 0, 0, 0);
        cornerState.setHeadOffset(1.2 - PotPhysicsState.HEAD, .5);
        cornerState.aim(1.5, 1.0);

        hangingState = new PotPhysicsState(0, 1.0, 0, 0);
        hangingState.setHeadOffset(1.0 + PotPhysicsState.HEAD,
                                   3.0 + PotPhysicsState.HEAD - (1.0 + PotPhysicsState.SHOULDER));
        hangingState.aim(hangingState.headRelU(), hangingState.headRelV() - .5);
    }

    @Benchmark
    public HammerPhysics.Impact substepFlat() {
        return HammerPhysics.substep(flatState, flatTerrain, 2.0, -1.0, P);
    }

    @Benchmark
    public HammerPhysics.Impact substepCorner() {
        return HammerPhysics.substep(cornerState, cornerTerrain, 4.0, 2.0, P);
    }

    @Benchmark
    public HammerPhysics.Impact substepHanging() {
        return HammerPhysics.substep(hangingState, hangingTerrain, 0.0, -2.0, P);
    }

    @Benchmark
    public void sliceStoneAndStairs(Blackhole bh) {
        LevelCollisionAdapter.sliceBlock(EmptyBlockGetter.INSTANCE,
                                         CollisionContext.empty(),
                                         BlockPos.ZERO,
                                         stone,
                                         plane,
                                         0,
                                         0,
                                         Surface.BASE,
                                         (whole, cut) -> bh.consume(cut));
        LevelCollisionAdapter.sliceBlock(EmptyBlockGetter.INSTANCE,
                                         CollisionContext.empty(),
                                         BlockPos.ZERO,
                                         stairs,
                                         plane,
                                         0,
                                         0,
                                         Surface.BASE,
                                         (whole, cut) -> bh.consume(cut));
    }
}
