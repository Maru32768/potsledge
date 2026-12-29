package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.PlatformBox;
import dev.marulabs.potsledge.PlatformEntity;
import dev.marulabs.potsledge.client.PlatformScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.HashSet;

import static dev.marulabs.potsledge.smoke.ClientSmokeMod.require;
import static dev.marulabs.potsledge.smoke.ClientSmokeMod.saveScreenshot;

final class CourseBlockSmoke {
    private static final BlockPos PLATFORM = new BlockPos(3, -59, 0);

    private CourseBlockSmoke() {
    }

    static void place(ServerPlayer player) {
        player.connection.teleport(6, -60, 3.5, 146, 7);
        var level = player.serverLevel();
        var state = CourseBlocks.PLATFORM.defaultBlockState();
        level.setBlockAndUpdate(PLATFORM, state);
        level.setBlockAndUpdate(PLATFORM.east(), CourseBlocks.STEEP_STAIRS.defaultBlockState());
        state.useWithoutItem(level,
                             player,
                             new BlockHitResult(Vec3.atCenterOf(PLATFORM), Direction.SOUTH, PLATFORM, false));
    }

    static void edit(Minecraft mc) throws IOException {
        require(mc.screen instanceof PlatformScreen, "editor did not open");
        var screen = (PlatformScreen) mc.screen;
        saveScreenshot(mc, "platform-editor.png");
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget) {
                require(widget.getX() >= 0 && widget.getRight() <= screen.width && widget.getY() >= 0
                        && widget.getBottom() <= screen.height, "editor widget outside viewport");
            }
        }
        var fields = screen.children()
                           .stream()
                           .filter(EditBox.class::isInstance)
                           .map(EditBox.class::cast)
                           .toList();
        var done = screen.children()
                         .stream()
                         .filter(Button.class::isInstance)
                         .map(Button.class::cast)
                         .findFirst()
                         .orElseThrow();
        require(fields.size() == 6 && done.active, "invalid editor defaults");
        fields.get(1)
              .setValue("0.9");
        require(!done.active, "out-of-cell edit accepted");
        fields.get(1)
              .setValue("0.6");
        fields.get(4)
              .setValue("0.1");
        require(done.active, "valid edit disabled");
        done.onPress();
    }

    static boolean editReceived(Minecraft mc) {
        var expected = new PlatformBox(0, 240, 0, 400, 40, 400);
        return mc.level.getBlockEntity(PLATFORM) instanceof PlatformEntity platform && platform.box()
                                                                                               .equals(expected);
    }

    static void verify(Minecraft mc) throws IOException {
        require(mc.screen == null, "editor did not close");
        require(editReceived(mc), "platform edit missing on client");
        var platform = (PlatformEntity) mc.level.getBlockEntity(PLATFORM);
        var renderer = mc.getBlockEntityRenderDispatcher()
                         .getRenderer(platform);
        require(renderer != null && renderer.shouldRender(platform,
                                                          Vec3.atCenterOf(PLATFORM)
                                                              .add(96, 0, 0)),
                "distant platform hidden inside a visible chunk");
        saveScreenshot(mc, "course-blocks.png");
        for (var state : CourseBlocks.STEEP_STAIRS.getStateDefinition()
                                                  .getPossibleStates()) {
            var faces = new HashSet<AABB>();
            var model = mc.getBlockRenderer()
                          .getBlockModel(state);
            for (var quad : model.getQuads(state, null, RandomSource.create(0))) {
                faces.add(faceBounds(quad));
            }
            for (var tread : state.getCollisionShape(mc.level, PLATFORM.east())
                                  .toAabbs()) {
                for (var direction : Direction.values()) {
                    var axis = direction.getAxis();
                    double at = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? tread.max(axis)
                            : tread.min(axis);
                    var face = switch (axis) {
                        case X -> new AABB(at, tread.minY, tread.minZ, at, tread.maxY, tread.maxZ);
                        case Y -> new AABB(tread.minX, at, tread.minZ, tread.maxX, at, tread.maxZ);
                        case Z -> new AABB(tread.minX, tread.minY, at, tread.maxX, tread.maxY, at);
                    };
                    require(faces.remove(face), "missing " + direction + " face at " + face + " on " + state);
                }
            }
            require(faces.isEmpty(), "extra faces on " + state);
        }
    }

    private static AABB faceBounds(BakedQuad quad) {
        int[] data = quad.getVertices();
        return new AABB(vertex(data, 0), vertex(data, data.length / 2));
    }

    private static Vec3 vertex(int[] data, int offset) {
        return new Vec3(coordinate(data[offset]), coordinate(data[offset + 1]), coordinate(data[offset + 2]));
    }

    private static double coordinate(int bits) {
        // Baked quarter turns use a float quaternion, so an edge at zero can end up at 2.98e-8.
        double value = Float.intBitsToFloat(bits);
        double exact = Math.rint(value * 16) / 16;
        require(Math.abs(value - exact) < 1e-6, "off-grid stair vertex " + value);
        return exact;
    }
}
