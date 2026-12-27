package dev.marulabs.potsledge.client;

import com.mojang.serialization.Dynamic;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.stage.Stage;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelSummary;
import net.minecraft.world.level.storage.LevelVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// The demo course as a row of the world list. The world exists only once somebody has played it, and deleting it
// brings the row back.
public final class DemoWorld {
    private static final Logger LOGGER = LoggerFactory.getLogger("potsledge");
    // The name of the save, and of the file in it that tells the demo from a player's own world of that name.
    public static final String ID = "potsledge-demo";
    private static final UUID POT = UUID.nameUUIDFromBytes(ID.getBytes(StandardCharsets.UTF_8));
    // Towards the pot, within reach of it.
    private static final float SPAWN_YAW = 180, SPAWN_PITCH = 17;

    private DemoWorld() {
    }

    // The game reads a row's icon, name and buttons from its summary, so the demo needs no row class of its own.
    public static final class Summary extends LevelSummary {
        private Summary() {
            super(settings(), neverPlayed(), ID, false, false, false, Path.of(""));
        }

        private static LevelVersion neverPlayed() {
            var tag = new CompoundTag();
            tag.putLong("LastPlayed", -1);
            return LevelVersion.parse(new Dynamic<>(NbtOps.INSTANCE, tag));
        }

        @Override
        public Path getIcon() {
            return FabricLoader.getInstance()
                               .getModContainer("potsledge")
                               .flatMap(mod -> mod.findPath("assets/potsledge/demo_icon.png"))
                               .orElseThrow();
        }

        @Override
        public Component getInfo() {
            return Component.translatable("screen.potsledge.demo.info");
        }

        @Override
        public boolean canEdit() {
            return false;
        }

        @Override
        public boolean canRecreate() {
            return false;
        }

        @Override
        public boolean canDelete() {
            return false;
        }
    }

    public static List<LevelSummary> offer(List<LevelSummary> worlds) {
        if (worlds.stream()
                  .anyMatch(world -> Files.exists(world.getIcon()
                                                       .resolveSibling(ID)))) {
            return worlds;
        }
        var offered = new ArrayList<>(worlds);
        offered.add(new Summary());
        return offered;
    }

    private static LevelSettings settings() {
        var rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT)
             .set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE)
             .set(false, null);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING)
             .set(false, null);
        rules.getRule(GameRules.RULE_SPAWN_RADIUS)
             .set(0, null);
        return new LevelSettings(Component.translatable("screen.potsledge.demo")
                                          .getString(),
                                 GameType.CREATIVE,
                                 false,
                                 Difficulty.PEACEFUL,
                                 true,
                                 rules,
                                 WorldDataConfiguration.DEFAULT);
    }

    public static void create(Minecraft mc) {
        var saves = mc.getLevelSource()
                      .getBaseDir();
        String name;
        try {
            // The game would create the world over whatever the folder holds, so it has to be a new one.
            name = FileUtil.findAvailableName(saves, ID, "");
            Files.createFile(Files.createDirectory(saves.resolve(name))
                                  .resolve(ID));
        } catch (IOException e) {
            LOGGER.error("Could not create the demo world", e);
            SystemToast.onWorldAccessFailure(mc, ID);
            return;
        }
        mc.createWorldOpenFlows()
          .createFreshLevel(name,
                            settings(),
                            new WorldOptions(0, false, false),
                            registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                                                    .getHolderOrThrow(WorldPresets.FLAT)
                                                    .value()
                                                    .createWorldDimensions(),
                            mc.screen);
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            // A world that has never ticked: the course goes in once, or again if the game died on the way.
            if (isDemo(server) && server.overworld()
                                        .getGameTime() == 0) {
                build(server.overworld());
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var player = handler.player;
            if (!isDemo(server) || player.getStats()
                                         .getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) > 0) {
                return;
            }
            // A first spawn ignores the angle of the world's spawn point.
            handler.teleport(player.getX(), player.getY(), player.getZ(), SPAWN_YAW, SPAWN_PITCH);
            player.sendSystemMessage(Component.translatable("message.potsledge.demo",
                                                            Component.keybind("key.use"),
                                                            Component.keybind("key.potsledge.rotate_plane_left"),
                                                            Component.keybind("key.potsledge.rotate_plane_right")));
        });
    }

    private static boolean isDemo(MinecraftServer server) {
        return Files.exists(server.getWorldPath(LevelResource.ROOT)
                                  .resolve(ID));
    }

    public static Stage stage() {
        try (var in = new BufferedReader(new InputStreamReader(Objects.requireNonNull(Stage.class.getResourceAsStream("stage.txt")),
                                                               StandardCharsets.UTF_8))) {
            return Stage.parse(in.lines()
                                 .toList());
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the demo course", e);
        }
    }

    private static void build(ServerLevel level) {
        var stage = stage();
        var start = stage.start();
        // Without shape updates, a block that hangs from one placed later stays where it is.
        stage.blocks()
             .forEach((at, block) -> level.setBlock(new BlockPos(at.get(0), Stage.GROUND + at.get(1), at.get(2)),
                                                    Stage.state(block),
                                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
        var pot = new PotEntity(PotSledge.POT, level);
        // Building again after a crash would otherwise add a second pot to one already saved.
        pot.setUUID(POT);
        pot.setPos(start.x() + .5, Stage.GROUND + start.y(), Stage.LANE * .5);
        pot.setPlane(0);
        level.addFreshEntity(pot);
        level.setDayTime(4000);
        level.setDefaultSpawnPos(new BlockPos(start.x(), Stage.GROUND, Stage.LANE + 2), SPAWN_YAW);
    }
}
