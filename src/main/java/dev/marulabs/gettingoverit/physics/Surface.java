package dev.marulabs.gettingoverit.physics;

import java.util.Map;
import java.util.Objects;

// How a block grips the pot's bottom and the head: in place of PhysicsParams' stoneFriction and gripSpeed.
public record Surface(double friction, double gripSpeed) {
    // Vanilla blocks at or above this friction (such as modded ice) inherit minecraft:ice when unlisted.
    public static final float SLIPPERY_VANILLA_FRICTION = .95f;

    // Ice, packed ice and blue ice each slide further than the one before, as a boat glides on them.
    public static final Map<String, Surface> DEFAULTS = Map.of(
            "minecraft:ice", new Surface(.03, 2),
            "minecraft:packed_ice", new Surface(.015, 1),
            "minecraft:blue_ice", new Surface(0, .5));

    public enum Source {
        CUSTOM,
        DEFAULT_TABLE,
        SLIPPERY_FALLBACK,
        GLOBAL_DEFAULT
    }

    public record Resolved(Surface surface, Source source) {
        public boolean hasTableEntry() {
            return source == Source.CUSTOM || source == Source.DEFAULT_TABLE;
        }
    }

    public Surface sanitized() {
        var p = PhysicsParams.DEFAULT.with("stoneFriction", friction).with("gripSpeed", gripSpeed).sanitized();
        return new Surface(p.stoneFriction(), p.gripSpeed());
    }

    public static Surface plainFallback(PhysicsParams params) {
        return new Surface(params.stoneFriction(), params.gripSpeed());
    }

    public static Surface slipperyFallback(PhysicsParams params, Map<String, Surface> surfaces) {
        return surfaces.getOrDefault("minecraft:ice", new Surface(0, params.gripSpeed()));
    }

    public static Surface resolveSurface(String blockId, boolean vanillaSlippery, Surface plain, Surface slippery,
            Map<String, Surface> surfaces) {
        var explicit = surfaces.get(blockId);
        if (explicit != null) return explicit;
        return vanillaSlippery ? slippery : plain;
    }

    public static Resolved resolve(String blockId, boolean vanillaSlippery, PhysicsParams params,
            Map<String, Surface> surfaces) {
        var explicit = surfaces.get(blockId);
        if (explicit != null) {
            var source = explicit.equals(DEFAULTS.get(blockId)) ? Source.DEFAULT_TABLE : Source.CUSTOM;
            return new Resolved(explicit, source);
        }
        if (vanillaSlippery) {
            return new Resolved(slipperyFallback(params, surfaces), Source.SLIPPERY_FALLBACK);
        }
        return new Resolved(plainFallback(params), Source.GLOBAL_DEFAULT);
    }

    public static boolean isDefaultEntry(String blockId, Map<String, Surface> surfaces) {
        return Objects.equals(surfaces.get(blockId), DEFAULTS.get(blockId));
    }
}
