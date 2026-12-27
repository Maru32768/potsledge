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
    // How long the pot stands still at a place before the player can go back there, and how far apart such
    // places are.
    private static final int FOOTHOLD_REST = 5 * HammerPhysics.STEPS;
    private static final double FOOTHOLD_GAP = 1;

    // The climb as it was when the pot came to rest: its last move may have grown since.
    private record Foothold(PotPhysicsState state, int moves, StageClimber.Move last, int substeps) {
        boolean near(PotPhysicsState pot) {
            return Math.hypot(Math.hypot(pot.x() - state.x(), pot.z() - state.z()), pot.v - state.v) < FOOTHOLD_GAP;
        }
    }

    private final StageTerrain terrain;
    private final StageClimber climber;
    private final List<StageClimber.Move> moves = new ArrayList<>();
    // Null while the pot is somewhere the replay would not be.
    private @Nullable PotPhysicsState twin;
    private int substeps, rested, still;
    private final List<Foothold> footholds = new ArrayList<>();
    private @Nullable Foothold returning;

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

    // Has the climb go on from the last foothold, or from the one before if the pot is still at the last, once
    // the pot is reset there. Returns where that is, or null with nowhere to go back to or a return on its way.
    public @Nullable PotPhysicsState goBack() {
        if (footholds.isEmpty() || returning != null) {
            return null;
        }
        if (footholds.size() > 1 && twin != null && footholds.getLast()
                                                             .near(twin)) {
            footholds.removeLast();
        }
        returning = footholds.getLast();
        return returning.state.copy();
    }

    @Override
    public PotPhysicsState onReset(PotPhysicsState state) {
        substeps = rested = still = 0;
        // Something else may reset the pot first, or in place of the return if the player got off.
        if (returning != null && !returning.near(state)) {
            returning = null;
        }
        if (returning != null) {
            while (footholds.getLast() != returning) {
                footholds.removeLast();
            }
            moves.subList(returning.moves, moves.size())
                 .clear();
            moves.set(returning.moves - 1, returning.last);
            substeps = returning.substeps;
            twin = returning.state.copy();
            returning = null;
            return twin.copy();
        }
        twin = terrain.start();
        compare(state);
        // A pot mounted anywhere else can still go back to a foothold of the climb so far.
        if (twin != null) {
            moves.clear();
            footholds.clear();
        }
        return state;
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
        still = state.load > 0 && Math.hypot(state.vu, state.vv) < .05 ? still + 1 : 0;
        // Going on from a whole tick keeps the ticks of the replay those of the climb.
        if (twin != null && still >= FOOTHOLD_REST && substeps % HammerPhysics.STEPS == 0
                && (footholds.isEmpty() || !footholds.getLast()
                                                     .near(twin))) {
            footholds.add(new Foothold(twin.copy(), moves.size(), moves.getLast(), substeps));
        }
    }

    private void add(StageClimber.Move move) {
        move.play(twin, terrain);
        if (!moves.isEmpty() && moves.getLast() instanceof StageClimber.Mouse last
                && move instanceof StageClimber.Mouse next && last.sameRate(next)) {
            moves.set(moves.size() - 1, new StageClimber.Mouse(last.u(), last.v(), last.shares(), last.substeps() + 1));
            return;
        }
        moves.add(move);
    }

    private void compare(PotPhysicsState state) {
        boolean same = twin.x() == state.x() && twin.v == state.v && twin.z() == state.z() && twin.vu == state.vu
                && twin.vv == state.vv && twin.angle == state.angle && twin.length == state.length
                && twin.plane.yawDeg() == state.plane.yawDeg();
        if (!same || substeps > StageClimber.MAX_ROUTE_SUBSTEPS) {
            twin = null;
        }
    }
}
