package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.ConveyorBlock;
import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.RampBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FastColor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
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
        player.connection.teleport(24, -60, 7, 180, 17);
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

    private static final BlockPos SLOPES = new BlockPos(32, -60, 2);

    static void placeRamps(ServerPlayer player) {
        var level = player.serverLevel();
        player.connection.teleport(35.5, -60, 8.5, 180, -2);
        int index = 0;
        for (var ramp : CourseBlocks.CONVEYOR_RAMPS.values()) {
            for (boolean ceiling : new boolean[]{false, true}) {
                var pos = SLOPES.offset(2 * index, ceiling ? 3 : 0, 0);
                var state = ramp.defaultBlockState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING,
                                          ceiling ? Direction.SOUTH : Direction.NORTH)
                                .setValue(BlockStateProperties.HALF, ceiling ? Half.TOP : Half.BOTTOM)
                                .setValue(ConveyorBlock.SPEED, index + 1)
                                .setValue(ConveyorBlock.REVERSED, ceiling);
                level.setBlockAndUpdate(pos, ramp.withSection(state, ceiling ? ramp.grade().sections - 1 : 0));
                if (ramp.grade() == RampBlock.Grade.DOUBLE) {
                    level.setBlockAndUpdate(ceiling ? pos.below() : pos.above(),
                                            ramp.withSection(state, ceiling ? 0 : 1));
                }
            }
            index++;
        }
    }

    static boolean rampsReady(Minecraft mc) {
        return mc.level.getBlockState(SLOPES.offset(6, 2, 0))
                       .is(CourseBlocks.CONVEYOR_RAMPS.get(RampBlock.Grade.DOUBLE));
    }

    static void verifyRamps(Minecraft mc) throws IOException {
        ClientSmokeMod.saveScreenshot(mc, "conveyor-ramps.png");
        for (var block : CourseBlocks.CONVEYOR_RAMPS.values()) {
            var item = mc.getItemRenderer()
                         .getModel(new ItemStack(block), mc.level, mc.player, 0);
            require(!item.isVanillaAdapter() && item.getQuads(null, null, RandomSource.create(0))
                                                    .size() == 13,
                    "missing ramp belt item " + block);
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                verifyBelt(mc, state, false);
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
        double midpoint = .5;
        if (state.getBlock() instanceof RampBlock ramp) {
            var profile = ramp.profile(state);
            surface = up.subtract(forward.scale(profile.rise()))
                        .normalize()
                        .scale(profile.ceiling() ? -1 : 1);
            midpoint = (profile.start() + profile.end()) * .5;
        } else {
            require(quads.size() == 12 + bars, "wrong speed marking " + state);
        }
        require(quads.stream()
                     .filter(quad -> quad.getVertices()[3] == FastColor.ABGR32.fromArgb32(0xFFFFB526))
                     .count() == bars,
                "wrong number of yellow bars " + state);
        int start = quads.size() - 6 - bars;
        require(start >= 4, "missing casing " + state);
        for (int i = start; i < quads.size(); i++) {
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
                require((centre.dot(axis) + .5 - midpoint) * speed < 0, "speed marks should trail the arrows " + state);
            }
        }
    }
}
