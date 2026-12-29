package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;

import java.util.List;

final class PhysicsTuningCatalog {
    record Spec(String name, double step, String format) {
        double min() {
            return PhysicsParams.min(name);
        }

        double max() {
            return PhysicsParams.max(name);
        }
    }

    static final List<Spec> SPECS = List.of(new Spec("mouseSensitivity", .05, "%.2f"),
                                            new Spec("soundVolume", 1, "%.0f%%"),
                                            new Spec("stoneFriction", .005, "%.3f"),
                                            new Spec("potGrip", .01, "%.2f"),
                                            new Spec("slimeBounce", .05, "%.2f"),
                                            new Spec("headGrip", .5, "%.1f"),
                                            new Spec("headSlip", .05, "%.2f"),
                                            new Spec("gripSpeed", .5, "%.1f"),
                                            new Spec("gravity", 1, "%.0f"),
                                            new Spec("airDrag", .01, "%.2f"),
                                            new Spec("bodyMass", .5, "%.1f"),
                                            new Spec("hammerBalance", .01, "%.2f"),
                                            new Spec("swingSpeed", 10, "%.0f"),
                                            new Spec("swingGain", 1, "%.0f"),
                                            new Spec("swingSoft", .01, "%.2f"),
                                            new Spec("swingForce", 5, "%.0f"),
                                            new Spec("extendSpeed", 1, "%.0f"),
                                            new Spec("extendReach", .05, "%.2f"),
                                            new Spec("extendForce", 10, "%.0f"),
                                            new Spec("cursorSlowGain", .05, "%.2f"),
                                            new Spec("cursorFastGain", .1, "%.1f"),
                                            new Spec("cursorGainSpeed", 500, "%.0f"),
                                            new Spec("cursorReturn", .1, "%.1f"),
                                            new Spec("cursorReturnReach", .05, "%.2f"),
                                            new Spec("cursorPin", .05, "%.2f"),
                                            new Spec("cursorPinMoving", .05, "%.2f"),
                                            new Spec("cameraFollow", .5, "%.1f"),
                                            new Spec("tiltRock", .05, "%.2f"),
                                            new Spec("tiltRighting", .5, "%.1f"));

    static final List<Spec> OWN_SPECS = SPECS.stream()
                                             .filter(spec -> PhysicsRules.OWN.contains(spec.name()))
                                             .toList();
    static final List<Spec> WORLD_SPECS = SPECS.stream()
                                               .filter(spec -> !PhysicsRules.OWN.contains(spec.name()))
                                               .toList();

    private PhysicsTuningCatalog() {
    }
}
