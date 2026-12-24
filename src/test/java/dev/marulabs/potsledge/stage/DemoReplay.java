package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PotDrive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class DemoReplay {
    public static final int FPS = 40;

    private DemoReplay() {
    }

    public static List<State> frames(Stage stage, StageTerrain terrain, Path route) throws IOException {
        var goal = stage.goal();
        var climber = new StageClimber(terrain::start,
                                       stage.turns(),
                                       new int[]{goal.x(), goal.y(), Stage.LANE / 2},
                                       Stage.GROUND,
                                       1);
        var frames = new ArrayList<State>();
        boolean reached = climber.replay(route, terrain, state -> frames.add(new PotDrive(state).pose()));
        return reached ? frames : List.of();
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
