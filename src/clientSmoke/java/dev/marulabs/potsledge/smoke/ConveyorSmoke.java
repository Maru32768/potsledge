package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.ConveyorBlock;
import dev.marulabs.potsledge.CourseBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.List;

import static dev.marulabs.potsledge.smoke.ClientSmokeMod.require;
import static dev.marulabs.potsledge.smoke.RampSmoke.vertex;

final class ConveyorSmoke {
    private static final BlockPos FIRST = new BlockPos(22, -60, 3);

    private ConveyorSmoke() {
    }

    private static BlockState belt(ConveyorBlock block, int index) {
        return block.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, block.wall() ? Direction.SOUTH : Direction.EAST)
                    .setValue(ConveyorBlock.SPEED, index + 1)
                    .setValue(ConveyorBlock.REVERSED, (index & 1) != 0);
    }

    static void place(ServerPlayer player) {
        var level = player.serverLevel();
        player.connection.teleport(24, -58.5, 7, 180, 26);
        for (int i = 0; i < 4; i++) {
            level.setBlockAndUpdate(FIRST.east(i), belt(CourseBlocks.CONVEYOR, i));
            level.setBlockAndUpdate(FIRST.offset(i, 1, -2), belt(CourseBlocks.WALL_CONVEYOR, i));
        }
    }

    static boolean ready(Minecraft mc) {
        return mc.level.getBlockState(FIRST.offset(3, 1, -2)) == belt(CourseBlocks.WALL_CONVEYOR, 3);
    }

    static void verify(Minecraft mc) throws IOException {
        ClientSmokeMod.saveScreenshot(mc, "conveyors.png");
        for (var block : List.of(CourseBlocks.CONVEYOR, CourseBlocks.WALL_CONVEYOR)) {
            var item = mc.getItemRenderer()
                         .getModel(new ItemStack(block), mc.level, mc.player, 0);
            require(!item.isVanillaAdapter() && item.getQuads(null, null, RandomSource.create(0))
                                                    .size() == 14,
                    "missing belt item " + block);
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                verifyBelt(mc, state, block.wall());
            }
        }
    }

    private static void verifyBelt(Minecraft mc, BlockState state, boolean wall) {
        var model = mc.getBlockRenderer()
                      .getBlockModel(state);
        require(!model.isVanillaAdapter(), "missing belt mesh " + state);
        require(mc.getModelManager()
                  .requiresRender(state, state.cycle(ConveyorBlock.SPEED))
                && mc.getModelManager()
                     .requiresRender(state, state.cycle(ConveyorBlock.REVERSED)),
                "belt changes must redraw " + state);
        var quads = model.getQuads(state, null, RandomSource.create(0));
        int speed = ConveyorBlock.speed(state);
        int bars = Math.abs(speed);
        var face = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        var forward = Vec3.atLowerCornerOf(face.getNormal());
        var up = new Vec3(0, 1, 0);
        var surface = wall ? forward : up;
        var axis = wall ? up : forward;
        require(quads.size() == 12 + bars, "wrong speed marking " + state);
        for (int i = 6; i < quads.size(); i++) {
            var quad = quads.get(i);
            Vec3 a = vertex(quad, 0), b = vertex(quad, 1), c = vertex(quad, 2), d = vertex(quad, 3);
            var normal = c.subtract(a)
                          .cross(d.subtract(b))
                          .normalize();
            require(normal.dot(surface) > .999, "inverted pattern " + state);
            if (i >= quads.size() - bars) {
                var centre = a.add(c)
                              .scale(.5)
                              .subtract(.5, .5, .5);
                require(centre.dot(axis) * speed < 0, "speed marks should trail the arrows " + state);
            }
        }
    }
}
