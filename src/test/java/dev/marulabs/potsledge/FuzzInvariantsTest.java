package dev.marulabs.potsledge;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.marulabs.potsledge.PotStateSyncC2SPayload.Layout;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import dev.marulabs.potsledge.stage.Stage;
import io.netty.buffer.Unpooled;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.constraints.StringLength;
import net.jqwik.api.lifecycle.BeforeContainer;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.Bootstrap;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class FuzzInvariantsTest {
    @BeforeContainer
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Property(tries = 200)
    void physicsRulesParseRejectsJunkAndSanitizesValidObjects(@ForAll @StringLength(max = 128) String raw) {
        try {
            PhysicsRules rules = PhysicsRules.parse(raw);
            assertEquals(rules.params()
                              .sanitized(),
                         rules.params());
            assertEquals(rules, PhysicsRules.parse(rules.toTree()));
        } catch (RuntimeException expected) {
            // Malformed or non-object JSON must fail with RuntimeException, never Error.
        }
    }

    @Example
    void physicsRulesParseSanitizesValidJsonInputs() {
        for (String raw : List.of("{}", "{\"gravity\":999,\"stoneFriction\":-5}")) {
            PhysicsRules rules = PhysicsRules.parse(raw);
            assertEquals(rules.params()
                              .sanitized(),
                         rules.params());
            assertEquals(rules, PhysicsRules.parse(rules.toTree()));
        }
    }

    @Property(tries = 120)
    void physicsRulesPatchedStaysSanitizedAndIdempotent(@ForAll long seed) {
        var random = new Random(seed);
        var patch = new JsonObject();
        patch.addProperty(PhysicsRules.VERSION, random.nextInt(-2, 15));
        for (var component : PhysicsParams.class.getRecordComponents()) {
            if (random.nextInt(4) == 0) {
                String name = component.getName();
                switch (random.nextInt(5)) {
                    case 0 -> patch.add(name, JsonNull.INSTANCE);
                    case 1 -> patch.addProperty(name, random.nextDouble(-1e6, 1e6));
                    case 2 -> patch.addProperty(name, "not-a-number");
                    case 3 -> patch.addProperty(name, random.nextBoolean());
                    default ->
                        patch.addProperty(name, random.nextDouble(PhysicsParams.min(name), PhysicsParams.max(name)));
                }
            }
        }
        var surfaces = new JsonObject();
        if (random.nextBoolean()) {
            var row = new JsonObject();
            row.addProperty("friction", random.nextDouble(-10, 50));
            row.addProperty("gripSpeed", random.nextDouble(-10, 100));
            surfaces.add("minecraft:stone", row);
        }
        if (random.nextBoolean()) {
            surfaces.add("minecraft:ice", JsonNull.INSTANCE);
        }
        patch.add(PhysicsRules.SURFACES, surfaces);

        PhysicsRules patched = PhysicsRules.DEFAULT.patched(patch);
        assertEquals(patched.params()
                            .sanitized(),
                     patched.params());
        assertEquals(patched, PhysicsRules.parse(patched.toTree()));
        for (var surface : patched.surfaces()
                                  .values()) {
            assertEquals(surface.sanitized(), surface);
        }
    }

    @Property(tries = 500)
    void potDecorationUnpackIsAlwaysValidAndRoundTrips(@ForAll int packed) {
        PotDecoration decoration = PotDecoration.unpack(packed);
        assertNotNull(decoration.material());
        assertTrue(decoration.level() >= 0 && decoration.level() <= PotDecoration.MAX_LEVEL);
        assertEquals(decoration.level() == 0, decoration.material() == PotDecoration.Material.NONE);
        assertEquals(decoration, PotDecoration.unpack(decoration.packed()));
    }

    @Property(tries = 200)
    void stageParseOnlyReturnsValidStageOrIllegalArgument(@ForAll @Size(max = 20) List<@StringLength(max = 40) String> lines) {
        try {
            Stage stage = Stage.parse(lines);
            assertNotNull(stage.start());
            assertNotNull(stage.goal());
            assertNotNull(stage.blocks());
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Property(tries = 120)
    void stateSyncCodecsRoundTripValidStates(@ForAll long seed, @ForAll Layout layout) {
        var random = new Random(seed);
        Strike strike = layout == Layout.STRIKE && random.nextBoolean() ? new Strike(random.nextDouble(-1000, 1000),
                                                                                     random.nextDouble(-64, 320),
                                                                                     random.nextDouble(-1000, 1000),
                                                                                     random.nextFloat() * 360f - 180f,
                                                                                     random.nextInt(1, 17))
                : null;
        var state = new State(random.nextDouble(-1000, 1000),
                              random.nextDouble(-64, 320),
                              random.nextDouble(-1000, 1000),
                              random.nextFloat() * 360f - 180f,
                              random.nextFloat() * 6f - 3f,
                              random.nextFloat() * 2f,
                              random.nextFloat() * 4f - 2f,
                              random.nextFloat() * 4f - 2f,
                              random.nextFloat() * 160f,
                              random.nextFloat() * 160f,
                              layout.compareTo(Layout.EFFECTS) >= 0 ? random.nextInt(0, 10_000) : 0,
                              layout.compareTo(Layout.EFFECTS) >= 0 ? random.nextFloat() * 160f : 0,
                              layout.compareTo(Layout.TILT) >= 0 ? random.nextFloat() * 1.8f - .9f : 0,
                              strike);
        var payload = new PotStateSyncC2SPayload(random.nextInt(0, 100_000), random.nextInt(0, 100_000), state, layout);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            layout.codec.encode(buf, payload);
            assertEquals(payload, layout.codec.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Property(tries = 200)
    void stateSyncCodecsRejectTruncatedOrGarbageBytesSafely(@ForAll long seed,
                                                            @ForAll Layout layout,
                                                            @ForAll @IntRange(min = 0, max = 128) int len) {
        var random = new Random(seed);
        byte[] bytes = new byte[len];
        random.nextBytes(bytes);
        var buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), RegistryAccess.EMPTY);
        try {
            layout.codec.decode(buf);
        } catch (RuntimeException expected) {
            // Short or malformed frames should throw codec/Netty exceptions only.
        } finally {
            buf.release();
        }
    }
}
