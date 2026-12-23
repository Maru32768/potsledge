package dev.marulabs.potsledge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.potsledge.physics.PhysicsRules;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

// The running world's PhysicsRules. They live in the world's own folder, so a copied world keeps them, and
// every player's client gets them, since the clients run the physics.
public final class WorldRules {
    private static final Logger LOGGER = LoggerFactory.getLogger("potsledge");
    private static final String FILE = "potsledge.json";
    // The level that vanilla's /gamerule asks for.
    private static final int EDIT_LEVEL = 2;
    private static PhysicsRules rules = PhysicsRules.DEFAULT;
    private static boolean persistAllowed = true;

    private WorldRules() {
    }

    // Holds the rules that a world without a file of its own starts from, and the client's own settings (PhysicsRules.OWN).
    public static Path configFile() {
        return FabricLoader.getInstance()
                           .getConfigDir()
                           .resolve(FILE);
    }

    private static Path worldFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT)
                     .resolve(FILE);
    }

    static void register() {
        PayloadTypeRegistry.playS2C()
                           .register(PhysicsRulesS2CPayload.TYPE, PhysicsRulesS2CPayload.CODEC);
        PayloadTypeRegistry.playC2S()
                           .register(PhysicsRulesPatchC2SPayload.TYPE, PhysicsRulesPatchC2SPayload.CODEC);
        ServerLifecycleEvents.SERVER_STARTING.register(server -> load(worldFile(server), configFile()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> send(handler.player, 0));
        ServerPlayNetworking.registerGlobalReceiver(PhysicsRulesPatchC2SPayload.TYPE, (packet, context) -> {
            var player = context.player();
            if (applyPatch(player, packet.patch())) {
                PlayerLookup.all(player.server)
                            .forEach(each -> send(each, each == player ? packet.id() : 0));
            } else {
                send(player, packet.id());
            }
        });
    }

    static PhysicsRules load(Path world, Path config) {
        rules = PhysicsRules.DEFAULT;
        persistAllowed = true;
        if (Files.exists(world)) {
            try {
                rules = read(world);
                return rules;
            } catch (IOException | RuntimeException e) {
                var aside = world.resolveSibling(FILE + ".broken");
                LOGGER.error("Could not read {}; keeping it as {} and starting over", world, aside, e);
                try {
                    Files.move(world, aside, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moving) {
                    LOGGER.error("Could not move {}", world, moving);
                    persistAllowed = false;
                    return rules;
                }
            }
        }
        if (Files.exists(config)) {
            try {
                rules = read(config);
            } catch (IOException | RuntimeException e) {
                LOGGER.error("Could not read {}", config, e);
            }
        }
        save(world, rules);
        return rules;
    }

    private static PhysicsRules read(Path file) throws IOException {
        var loaded = PhysicsRules.parse(Files.readString(file));
        if (!PhysicsRulesS2CPayload.fits(loaded.toTree()
                                               .toString())) {
            throw new IOException("The settings are too long to send");
        }
        return loaded;
    }

    public static boolean applyPatch(ServerPlayer player, String raw) {
        return canEdit(player) && patch(raw, worldFile(player.server));
    }

    // Whether the patch changed anything.
    static boolean patch(String raw, Path world) {
        PhysicsRules next;
        try {
            var patch = JsonParser.parseString(raw)
                                  .getAsJsonObject();
            // A name that is no block's would stay in the file and in every player's copy for good.
            if (patch.get(PhysicsRules.SURFACES) instanceof JsonObject rows) {
                rows.entrySet()
                    .removeIf(row -> !rules.surfaces()
                                           .containsKey(row.getKey())
                            && !isBlock(row.getKey()));
            }
            next = rules.patched(patch);
        } catch (RuntimeException e) {
            LOGGER.warn("Ignored a malformed settings patch: {}", e.toString());
            return false;
        }
        if (next.equals(rules)) {
            return false;
        }
        if (!PhysicsRulesS2CPayload.fits(next.toTree()
                                             .toString())) {
            LOGGER.warn("Ignored a settings patch that makes them too long to send");
            return false;
        }
        if (!persistAllowed) {
            LOGGER.error("Refusing to overwrite {} after failing to move it aside", world);
            return false;
        }
        if (!save(world, next)) {
            return false;
        }
        rules = next;
        return true;
    }

    private static boolean isBlock(String id) {
        var location = ResourceLocation.tryParse(id);
        return location != null && BuiltInRegistries.BLOCK.containsKey(location);
    }

    private static boolean save(Path world, PhysicsRules next) {
        try {
            write(world, PhysicsRules.pretty(next.toTree()));
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not save {}", world, e);
            return false;
        }
    }

    // A write cut short leaves the old file whole.
    public static void write(Path file, String text) throws IOException {
        var next = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(next, text);
        Files.move(next, file, StandardCopyOption.ATOMIC_MOVE);
    }

    private static boolean canEdit(ServerPlayer player) {
        return player.hasPermissions(EDIT_LEVEL) || player.server.isSingleplayerOwner(player.getGameProfile());
    }

    private static void send(ServerPlayer player, int answered) {
        // An older copy of the mod does not know the packet and plays by its own config file.
        if (!ServerPlayNetworking.canSend(player, PhysicsRulesS2CPayload.TYPE)) {
            return;
        }
        String json = rules.toTree()
                           .toString();
        if (!PhysicsRulesS2CPayload.fits(json)) {
            LOGGER.error("The settings are too long to send to {}", player.getScoreboardName());
            return;
        }
        ServerPlayNetworking.send(player, new PhysicsRulesS2CPayload(answered, canEdit(player), json));
    }
}
