package dev.marulabs.potsledge;

import dev.marulabs.potsledge.PotStateSyncC2SPayload.Layout;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static net.minecraft.network.syncher.EntityDataSerializers.FLOAT;
import static net.minecraft.network.syncher.EntityDataSerializers.INT;
import static org.junit.jupiter.api.Assertions.*;

public class WireCompatibilityTest {
    private static final String PLAIN = "ac02 818001 3ff2000000000000 c002000000000000 400c000000000000 "
            + "42270000 bf600000 3fd00000 bfa00000 40080000 41780000 40d80000";
    private static final String EFFECTS = PLAIN + " 8906 40e40000";
    private static final String TILT = EFFECTS + " bec00000";
    private static final String STRIKE = TILT + " 01 c021000000000000 4022800000000000 4024c00000000000 c28f0000 c9";

    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    public static <T extends CustomPacketPayload> void verify(String path,
                                                              StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                              T sample,
                                                              String hex) {
        assertEquals("potsledge:" + path,
                     sample.type()
                           .id()
                           .toString());
        byte[] expected = HexFormat.of()
                                   .parseHex(hex.replace(" ", ""));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            codec.encode(buffer, sample);
            assertArrayEquals(expected, ByteBufUtil.getBytes(buffer), path);
            buffer.clear();
            buffer.writeBytes(expected);
            assertEquals(sample, codec.decode(buffer), path);
            assertFalse(buffer.isReadable(), path);
        } finally {
            buffer.release();
        }
    }

    public static PotStateSyncC2SPayload pose(Layout layout, int block, float speed, float tilt, Strike strike) {
        var state = new State(1.125,
                              -2.25,
                              3.5,
                              41.75f,
                              -.875f,
                              1.625f,
                              -1.25f,
                              2.125f,
                              15.5f,
                              6.75f,
                              block,
                              speed,
                              tilt,
                              strike);
        return new PotStateSyncC2SPayload(300, 16385, state, layout);
    }

    @Test
    void eachStateLayoutKeepsItsIdAndFieldOrder() {
        verify("state", Layout.PLAIN.codec, pose(Layout.PLAIN, 0, 0, 0, null), PLAIN);
        verify("state_effects", Layout.EFFECTS.codec, pose(Layout.EFFECTS, 777, 7.125f, 0, null), EFFECTS);
        verify("state_tilt", Layout.TILT.codec, pose(Layout.TILT, 777, 7.125f, -.375f, null), TILT);
        verify("state_strike", Layout.STRIKE.codec, pose(Layout.STRIKE, 777, 7.125f, -.375f, null), TILT + " 00");
        var strike = new Strike(-8.5, 9.25, 10.375, -71.5f, 201);
        verify("state_strike", Layout.STRIKE.codec, pose(Layout.STRIKE, 777, 7.125f, -.375f, strike), STRIKE);
    }

    @Test
    void rulesCountUtf8Bytes() {
        verify("rules",
               PhysicsRulesS2CPayload.CODEC,
               new PhysicsRulesS2CPayload(16385, true, "{\"壺\":1}"),
               "818001 01 09 7b22e5a3ba223a317d");
    }

    @Test
    void syncedDataKeepsItsFieldAndSerializerOrder() throws IllegalAccessException {
        record Entry(String name, EntityDataAccessor<?> accessor) {
        }
        var entries = new ArrayList<Entry>();
        for (var field : PotEntity.class.getDeclaredFields()) {
            if (field.getType() == EntityDataAccessor.class) {
                field.setAccessible(true);
                entries.add(new Entry(field.getName(), (EntityDataAccessor<?>) field.get(null)));
            }
        }
        entries.sort(Comparator.comparingInt(entry -> entry.accessor()
                                                           .id()));
        assertEquals(List.of("YAW", "ANGLE", "LENGTH", "TARGET_U", "TARGET_V", "SHAKE", "GENERATION"),
                     entries.stream()
                            .map(Entry::name)
                            .toList());
        assertEquals(List.of(FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, INT, INT),
                     entries.stream()
                            .map(entry -> entry.accessor()
                                               .serializer())
                            .toList());
    }

    @Test
    void selectNewestPicksHighestSupportedLayoutForLegacyServers() {
        assertEquals(Layout.PLAIN, Layout.selectNewest(type -> false));
        assertEquals(Layout.PLAIN, Layout.selectNewest(type -> type.equals(Layout.PLAIN.type)));
        assertEquals(Layout.EFFECTS, Layout.selectNewest(type -> type.equals(Layout.EFFECTS.type)));
        assertEquals(Layout.TILT,
                     Layout.selectNewest(type -> type.equals(Layout.PLAIN.type) || type.equals(Layout.TILT.type)));
        assertEquals(Layout.STRIKE, Layout.selectNewest(type -> true));
    }

    // PotSledge.id triggers entity and item registration, which needs Fabric's changes to vanilla bootstrap.
    // Isolate these three payloads with the real id method but no registry initialization.
    @Test
    void payloadsUsingTheModEntryPointKeepTheirIdsAndBytes() throws ReflectiveOperationException, IOException {
        var loader = new PacketLoader();
        loader.define(PotSledge.class);
        loader.define(PotCorrection.class);
        loader.define(PotDismountC2SPayload.class);
        loader.define(PhysicsRulesPatchC2SPayload.class);
        loader.define(ModPackets.class)
              .asSubclass(Runnable.class)
              .getConstructor()
              .newInstance()
              .run();
    }

    private static final class PacketLoader extends ClassLoader {
        PacketLoader() {
            super(WireCompatibilityTest.class.getClassLoader());
        }

        Class<?> define(Class<?> type) throws IOException {
            byte[] bytes;
            try (var input = type.getResourceAsStream("/" + type.getName()
                                                                .replace('.', '/')
                    + ".class")) {
                bytes = input.readAllBytes();
            }
            if (type == PotSledge.class) {
                var node = new ClassNode();
                new ClassReader(bytes).accept(node, 0);
                node.methods.removeIf(method -> method.name.equals("<clinit>"));
                var writer = new ClassWriter(0);
                node.accept(writer);
                bytes = writer.toByteArray();
            }
            return defineClass(type.getName(), bytes, 0, bytes.length);
        }
    }

    public static final class ModPackets implements Runnable {
        @Override
        public void run() {
            verify("correction", PotCorrection.CODEC, new PotCorrection(pose(Layout.PLAIN, 0, 0, 0, null)), PLAIN);
            verify("dismount", PotDismountC2SPayload.CODEC, new PotDismountC2SPayload(300), "ac02");
            verify("rules_patch",
                   PhysicsRulesPatchC2SPayload.CODEC,
                   new PhysicsRulesPatchC2SPayload(300, "{\"壺\":1}"),
                   "ac02 09 7b22e5a3ba223a317d");
        }
    }
}
