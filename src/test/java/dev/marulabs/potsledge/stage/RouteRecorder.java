package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

// Writes down a player's climb as a route. A twin of the pot takes the same input over the terrain the replay
// will use, so a climb the replay could not repeat is known at the moment it parts from it, not at the summit.
public final class RouteRecorder implements PotDrive.Recorder {
    private static final int REST = 20 * HammerPhysics.STEPS;

    private final StageTerrain terrain;
    private final StageClimber climber;
    private final List<StageClimber.Move> moves = new ArrayList<>();
    // Null while the pot is somewhere the replay would not be.
    private @Nullable PotPhysicsState twin;
    private int substeps, rested;
    private long bytes;

    public RouteRecorder(Stage stage) {
        terrain = StageTerrain.of(stage);
        climber = StageClimber.forStage(stage, terrain, 1, 0)
                              .forPlayer();
    }

    public boolean recording() {
        return twin != null;
    }

    // Only once the pot has come to rest on the summit.
    public boolean save(Path file) throws IOException {
        if (twin == null || rested < REST || !climber.staysAtGoal(twin, terrain)) {
            return false;
        }
        climber.prove(moves, file, terrain);
        return true;
    }

    @Override
    public void onReset(PotPhysicsState state) {
        moves.clear();
        substeps = rested = 0;
        bytes = 0;
        twin = terrain.start();
        compare(state);
    }

    @Override
    public void onTurn(PotPhysicsState state) {
        if (twin != null) {
            add(new StageClimber.Yaw(state.plane.yawDeg()));
            compare(state);
        }
    }

    @Override
    public void onSubstep(PotPhysicsState state, double frameU, double frameV, int shares) {
        if (twin == null) {
            return;
        }
        // Adding zero turns a negative zero into the one that is written.
        add(new StageClimber.Mouse(frameU + 0.0, frameV + 0.0, shares, 1));
        substeps++;
        rested = climber.atGoal(twin) ? rested + 1 : 0;
        compare(state);
    }

    private void add(StageClimber.Move move) {
        move.play(twin, terrain);
        if (!moves.isEmpty() && moves.getLast() instanceof StageClimber.Mouse last
                && move instanceof StageClimber.Mouse next && last.sameRate(next)) {
            moves.set(moves.size() - 1, new StageClimber.Mouse(last.u(), last.v(), last.shares(), last.substeps() + 1));
            return;
        }
        moves.add(move);
        // A few digits more than the line has now, for the substeps it may still gain.
        bytes += StageClimber.line(move)
                             .length()
                + 8;
    }

    private void compare(PotPhysicsState state) {
        boolean same = twin.x() == state.x() && twin.v == state.v && twin.z() == state.z() && twin.vu == state.vu
                && twin.vv == state.vv && twin.angle == state.angle && twin.length == state.length
                && twin.plane.yawDeg() == state.plane.yawDeg();
        if (!same || substeps > StageClimber.MAX_ROUTE_SUBSTEPS || bytes > StageClimber.MAX_ROUTE_BYTES) {
            twin = null;
        }
    }
}
