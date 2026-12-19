package dev.marulabs.gettingoverit.physics;

import java.util.Map;

// How a block grips the pot's bottom and the head: in place of PhysicsParams' stoneFriction and gripSpeed.
public record Surface(double friction, double gripSpeed) {
    // Ice, packed ice and blue ice each slide further than the one before, as a boat glides on them.
    public static final Map<String, Surface> DEFAULTS = Map.of(
            "minecraft:ice", new Surface(.03, 2),
            "minecraft:packed_ice", new Surface(.015, 1),
            "minecraft:blue_ice", new Surface(0, .5));

    public Surface sanitized() {
        var p = PhysicsParams.DEFAULT.with("stoneFriction", friction).with("gripSpeed", gripSpeed).sanitized();
        return new Surface(p.stoneFriction(), p.gripSpeed());
    }
}
