package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;

import java.util.List;

public final class SolverBudget {
    private SolverBudget() {
    }

    // Advances the state by one substep and returns the solves its budget had left. The solver cuts
    // friction short on its last solve, so a result of 2 or more means the substep settled in full.
    public static int substep(PotPhysicsState state, List<Box> terrain, double u, double v, PhysicsParams params) {
        return HammerPhysics.substepWithSolver(state, terrain, u, v, params)
                            .remainingSolves();
    }
}
