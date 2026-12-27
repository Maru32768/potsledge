package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.client.DemoWorld;
import dev.marulabs.potsledge.stage.Stage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static dev.marulabs.potsledge.smoke.ClientSmokeMod.require;

// Plays the demo course from an empty world list, comes back to it, and deletes it.
final class DemoWorldSmoke {
    private enum Step {
        OFFERED,
        BUILT,
        LISTED,
        REOPENED,
        OFFERED_AGAIN,
        DONE
    }

    private Step step = Step.OFFERED;
    private int ticks;

    boolean done() {
        return step == Step.DONE;
    }

    void tick(Minecraft mc) throws IOException {
        if (mc.getOverlay() != null) {
            return;
        }
        switch (step) {
            case OFFERED -> {
                var entry = onlyWorld(mc);
                if (entry != null) {
                    require(!Files.exists(folder(mc)), "the demo world must not exist before it is played");
                    // The game does not list this folder, and the demo must not move into it.
                    Files.createDirectories(taken(mc));
                    ClientSmokeMod.saveScreenshot(mc, "world-list.png");
                    // Opening a world runs client ticks of its own.
                    next(Step.BUILT);
                    entry.joinWorld();
                }
            }
            case BUILT -> {
                if (playedFor(mc, 60)) {
                    require(mc.crosshairPickEntity instanceof PotEntity,
                            "the player must start with the pot in reach, not looking at " + mc.hitResult);
                    ClientSmokeMod.saveScreenshot(mc, "demo.png");
                    onServer(mc, server -> {
                        requireCourse(server);
                        var pots = pots(server);
                        require(pots.size() == 1, "expected one pot, found " + pots.size());
                        pots.getFirst()
                            .discard();
                    });
                    leave(mc, Step.LISTED);
                }
            }
            case LISTED -> {
                var entry = onlyWorld(mc);
                if (entry != null) {
                    require(Files.exists(folder(mc)), "the demo world must be saved");
                    next(Step.REOPENED);
                    entry.joinWorld();
                }
            }
            case REOPENED -> {
                if (playedFor(mc, 20)) {
                    onServer(mc,
                             server -> require(pots(server).isEmpty(), "reopening must not build the course again"));
                    leave(mc, Step.OFFERED_AGAIN);
                }
            }
            case OFFERED_AGAIN -> {
                var entry = onlyWorld(mc);
                if (entry != null) {
                    if (Files.exists(folder(mc))) {
                        entry.doDeleteWorld();
                        mc.setScreen(new SelectWorldScreen(new TitleScreen()));
                        ticks = 0;
                    } else {
                        try (var files = Files.list(taken(mc))) {
                            require(files.findAny()
                                         .isEmpty(),
                                    "the demo used a folder that was already there");
                        }
                        next(Step.DONE);
                        mc.setScreen(new TitleScreen());
                    }
                }
            }
            case DONE -> {
            }
        }
    }

    private void next(Step next) {
        step = next;
        ticks = 0;
    }

    private void leave(Minecraft mc, Step next) {
        next(next);
        mc.level.disconnect();
        mc.disconnect();
        mc.setScreen(new TitleScreen());
    }

    private WorldSelectionList.WorldListEntry onlyWorld(Minecraft mc) {
        if (!(mc.screen instanceof SelectWorldScreen)) {
            mc.setScreen(new SelectWorldScreen(new TitleScreen()));
            ticks = 0;
            return null;
        }
        // The list reads the saves on another thread.
        if (++ticks < 20) {
            return null;
        }
        var rows = mc.screen.children()
                            .stream()
                            .filter(WorldSelectionList.class::isInstance)
                            .flatMap(list -> ((WorldSelectionList) list).children()
                                                                        .stream())
                            .toList();
        require(rows.size() == 1 && rows.getFirst() instanceof WorldSelectionList.WorldListEntry,
                "the list must hold the demo alone, not " + rows);
        return (WorldSelectionList.WorldListEntry) rows.getFirst();
    }

    private boolean playedFor(Minecraft mc, int least) {
        return mc.level != null && mc.player != null && mc.screen == null && mc.getSingleplayerServer() != null
                && ++ticks >= least;
    }

    private static Path taken(Minecraft mc) {
        return mc.getLevelSource()
                 .getBaseDir()
                 .resolve(DemoWorld.ID);
    }

    private static Path folder(Minecraft mc) {
        return taken(mc).resolveSibling(DemoWorld.ID + " (1)");
    }

    private static void onServer(Minecraft mc, Consumer<MinecraftServer> check) {
        var server = mc.getSingleplayerServer();
        server.submit(() -> check.accept(server))
              .join();
    }

    private static void requireCourse(MinecraftServer server) {
        var level = server.overworld();
        for (var block : DemoWorld.stage()
                                  .blocks()
                                  .entrySet()) {
            var at = block.getKey();
            var pos = new BlockPos(at.get(0), Stage.GROUND + at.get(1), at.get(2));
            var found = level.getBlockState(pos);
            require(found.is(Stage.state(block.getValue())
                                  .getBlock()),
                    "the course has " + found + " at " + pos + " instead of " + block.getValue());
        }
    }

    private static List<? extends PotEntity> pots(MinecraftServer server) {
        return server.overworld()
                     .getEntities(PotSledge.POT, pot -> true);
    }
}
