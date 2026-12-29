package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.RampProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.List;

import static dev.marulabs.potsledge.smoke.ClientSmokeMod.require;

final class RampSmoke {
    private RampSmoke() {
    }

    static void place(ServerPlayer player) {
        var level = player.serverLevel();
        player.connection.teleport(10, -60, 8.5, 180, -3);
        int x = 4;
        for (var grade : RampBlock.Grade.values()) {
            x += 2;
            for (boolean ceiling : new boolean[]{false, true}) {
                var block = (ceiling ? CourseBlocks.ICE_RAMPS : CourseBlocks.STONE_RAMPS).get(grade);
                var state = block.defaultBlockState()
                                 .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                                 .setValue(BlockStateProperties.HALF, ceiling ? Half.TOP : Half.BOTTOM);
                var pos = new BlockPos(x, ceiling ? -57 : -60, 2);
                level.setBlockAndUpdate(pos, block.withSection(state, ceiling ? grade.sections - 1 : 0));
                if (grade == RampBlock.Grade.DOUBLE) {
                    level.setBlockAndUpdate(ceiling ? pos.below() : pos.above(),
                                            block.withSection(state, ceiling ? 0 : 1));
                }
            }
        }
    }

    static void verify(Minecraft mc) throws IOException {
        ClientSmokeMod.saveScreenshot(mc, "ramps.png");
        for (var set : List.of(CourseBlocks.STONE_RAMPS, CourseBlocks.ICE_RAMPS)) {
            for (var block : set.values()) {
                var item = mc.getItemRenderer()
                             .getModel(new ItemStack(block), mc.level, mc.player, 0);
                require(!item.isVanillaAdapter() && item.getQuads(null, null, RandomSource.create(0))
                                                        .size() == 5,
                        "missing ramp item " + block);
                for (var state : block.getStateDefinition()
                                      .getPossibleStates()) {
                    var model = mc.getBlockRenderer()
                                  .getBlockModel(state);
                    require(!model.isVanillaAdapter(), "ramp not wrapped " + state);
                    verifyFace(block.profile(state), model, state);
                    if (block.grade().sections > 1) {
                        require(mc.getModelManager()
                                  .requiresRender(state,
                                                  block.withSection(state,
                                                                    (block.section(state)
                                                                            + 1) % block.grade().sections)),
                                "a section change must invalidate the chunk mesh " + state);
                    }
                }
            }
        }
    }

    private static void verifyFace(RampProfile shape, BakedModel model, BlockState state) {
        int ramps = 0;
        for (var quad : model.getQuads(state, null, RandomSource.create(0))) {
            Vec3 a = vertex(quad, 0), b = vertex(quad, 1), c = vertex(quad, 2), d = vertex(quad, 3);
            var normal = c.subtract(a)
                          .cross(d.subtract(b))
                          .normalize();
            require(normal.lengthSqr() > .99, "degenerate face " + state);
            if (Math.abs(normal.y) > 1e-5 && Math.abs(normal.y) < .99999) {
                ramps++;
                require((normal.y < 0) == shape.ceiling(), "inverted incline " + state);
                for (Vec3 vertex : List.of(a, b, c, d)) {
                    var facing = shape.facing();
                    double q = .5 + (vertex.x - .5) * facing.getStepX() + (vertex.z - .5) * facing.getStepZ();
                    require(Math.abs(vertex.y - shape.base() - shape.rise() * q) < 1e-6,
                            "mesh missed the surface " + state);
                }
            }
        }
        require(ramps == 1, "expected a single incline " + state);
    }

    private static Vec3 vertex(BakedQuad quad, int index) {
        int[] data = quad.getVertices();
        int off = index * data.length / 4;
        return new Vec3(Float.intBitsToFloat(data[off]),
                        Float.intBitsToFloat(data[off + 1]),
                        Float.intBitsToFloat(data[off + 2]));
    }
}
