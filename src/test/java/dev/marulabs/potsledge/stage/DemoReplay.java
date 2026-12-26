package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PotDrive;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

public final class DemoReplay {
    public static final int FPS = 40;

    private DemoReplay() {
    }

    public static List<State> frames(Stage stage, StageTerrain terrain, Path route) throws IOException {
        var climber = StageClimber.forStage(stage, terrain, 1, 0);
        var frames = new ArrayList<State>();
        boolean reached = climber.replay(route, terrain, state -> frames.add(new PotDrive(state).pose()));
        return reached ? frames : List.of();
    }

    public static void forEachDisplayBlock(BiConsumer<BlockPos, BlockState> place) {
        for (int x = -10; x < 10; x++) {
            for (int z = 26; z <= 40; z++) {
                int top = Math.clamp(90 - z, 58, 61);
                for (int y = 58; y <= top; y++) {
                    var block = y == top ? Blocks.SMOOTH_QUARTZ : Blocks.STRIPPED_SPRUCE_WOOD;
                    place.accept(new BlockPos(x, y, z), block.defaultBlockState());
                }
            }
        }
    }

    public static Set<ChunkPos> captureChunks(StageTerrain terrain, List<State> frames, ChunkTrackingView view) {
        var chunks = new HashSet<ChunkPos>();
        terrain.forEachBlock((pos, block) -> chunks.add(new ChunkPos(pos)));
        forEachDisplayBlock((pos, block) -> chunks.add(new ChunkPos(pos)));
        // The implicit flat ground can carry the pot through chunks with no hand-placed blocks.
        for (var frame : frames) {
            chunks.add(new ChunkPos(BlockPos.containing(frame.x(), frame.y(), frame.z())));
        }
        for (var chunk : chunks) {
            if (!view.contains(chunk)) {
                throw new IllegalStateException("Capture chunk " + chunk + " is outside the capture player's view");
            }
        }
        return chunks;
    }

    static void prepare(Path root, int trialLimit) throws Exception {
        var out = Files.createDirectories(root.resolve("build/demo-replay"));
        var drawing = Files.copy(root.resolve("demo/stage.txt"),
                                 out.resolve("stage.txt"),
                                 StandardCopyOption.REPLACE_EXISTING);
        var stage = Stage.parse(Files.readAllLines(drawing));
        var terrain = StageTerrain.of(stage);
        var route = out.resolve("climb.txt");
        for (Path candidate : List.of(root.resolve("demo/climb.txt"), root.resolve("build/climb.txt"), route)) {
            if (Files.isRegularFile(candidate) && !frames(stage, terrain, candidate).isEmpty()) {
                System.out.println("Verified demo route: " + candidate);
                Files.copy(candidate, route, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        }
        System.out.println("No saved route reaches the summit. Searching for a new climb.");
        StageClimber.solve(stage, terrain, 1, trialLimit, 0, route);
    }

    public static void main(String[] args) throws Exception {
        prepare(Path.of(System.getProperty("stage.root")), StageClimber.DEFAULT_TRIALS);
    }
}
