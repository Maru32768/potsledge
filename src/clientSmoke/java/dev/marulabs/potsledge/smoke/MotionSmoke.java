package dev.marulabs.potsledge.smoke;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.marulabs.potsledge.ConveyorBlock;
import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.CourseMotion;
import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import dev.marulabs.potsledge.CourseMotionEntity;
import dev.marulabs.potsledge.MovingPart;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.client.MotionScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.ByteOrder;
import java.util.ArrayList;

import static dev.marulabs.potsledge.smoke.ClientSmokeMod.require;
import static dev.marulabs.potsledge.smoke.ClientSmokeMod.saveScreenshot;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

final class MotionSmoke {
    private static final BlockPos PLATE = new BlockPos(45, -58, 3);
    private static final BlockPos RAMP = PLATE.offset(2, -2, 1);
    private static final Cleats SPACING = new Cleats(51);
    private static final Travel TRAVEL = new Travel(125, 80);

    private enum Step {
        PENDING,
        WORLD,
        CLEATS,
        SPACING_SYNC,
        DECK,
        CLOCK_SYNC,
        VIEW
    }

    private Step step = Step.PENDING;
    private int ticks;

    boolean started() {
        return step != Step.PENDING;
    }

    void start(Minecraft mc, ClientSmokeMod smoke) {
        step = Step.WORLD;
        smoke.onServer(mc, MotionSmoke::place);
    }

    private static void place(ServerPlayer player) {
        var level = player.serverLevel();
        player.connection.teleport(45.5, -60, 7.9, 180, 0);
        level.setBlockAndUpdate(PLATE, CourseBlocks.MOVING_PLATFORM.defaultBlockState());
        var ramp = CourseBlocks.CLEATED_RAMPS.get(RampBlock.Grade.DOUBLE);
        var slope = ramp.defaultBlockState()
                        .setValue(HORIZONTAL_FACING, Direction.EAST);
        level.setBlockAndUpdate(RAMP, slope);
        level.setBlockAndUpdate(RAMP.above(), ramp.withSection(slope, 1));
        var floor = CourseBlocks.CLEATED_CONVEYOR.defaultBlockState()
                                                 .setValue(HORIZONTAL_FACING, Direction.EAST);
        var wall = CourseBlocks.CLEATED_WALL_CONVEYOR.defaultBlockState()
                                                     .setValue(HORIZONTAL_FACING, Direction.SOUTH);
        for (int i = 1; i <= 4; i++) {
            level.setBlockAndUpdate(RAMP.west(i), floor);
        }
        for (int i = 0; i < 3; i++) {
            level.setBlockAndUpdate(RAMP.west(5)
                                        .above(i),
                                    wall);
        }
    }

    private static void open(ServerPlayer player, BlockPos pos, ItemStack item) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var result = player.gameMode.useItemOn(player, player.serverLevel(), item, InteractionHand.MAIN_HAND, hit);
        require(result.consumesAction(), "motion editor interaction " + result);
    }

    private static boolean synced(Minecraft mc, BlockPos pos, CourseMotion settings) {
        return mc.level.getBlockEntity(pos) instanceof CourseMotionEntity entity && entity.motion()
                                                                                          .equals(settings);
    }

    boolean tick(Minecraft mc, ClientSmokeMod smoke) throws IOException {
        require(++ticks < 100, "motion smoke timed out at " + step);
        var before = step;
        switch (step) {
            case PENDING -> throw new AssertionError("motion smoke not started");
            case WORLD -> {
                if (synced(mc, RAMP.above(), Cleats.DEFAULT) && synced(mc, PLATE, Travel.DEFAULT)) {
                    smoke.onServer(mc, player -> open(player, RAMP, new ItemStack(Items.STICK)));
                    step = Step.CLEATS;
                }
            }
            case CLEATS -> {
                if (mc.screen instanceof MotionScreen screen && ticks > 5) {
                    edit(mc, screen, false);
                    step = Step.SPACING_SYNC;
                }
            }
            case SPACING_SYNC -> {
                if (mc.screen == null && synced(mc, RAMP, SPACING) && synced(mc, RAMP.above(), SPACING)) {
                    smoke.onServer(mc, player -> open(player, PLATE, ItemStack.EMPTY));
                    step = Step.DECK;
                }
            }
            case DECK -> {
                if (mc.screen instanceof MotionScreen screen && ticks > 5) {
                    edit(mc, screen, true);
                    step = Step.CLOCK_SYNC;
                }
            }
            case CLOCK_SYNC -> {
                if (mc.screen == null && synced(mc, PLATE, TRAVEL)) {
                    var deck = (CourseMotionEntity) mc.level.getBlockEntity(PLATE);
                    require(deck.startTick() > 0 && Math.abs(mc.level.getGameTime() - deck.startTick()) < 100,
                            "missing server start tick");
                    step = Step.VIEW;
                }
            }
            case VIEW -> {
                if (ticks == 20) {
                    saveScreenshot(mc, "moving-course.png");
                    verifyModels(mc);
                } else if (ticks == 58) {
                    saveScreenshot(mc, "moving-course-return.png");
                    return true;
                }
            }
        }
        if (before != step) {
            ticks = 0;
        }
        return false;
    }

    private static void edit(Minecraft mc, MotionScreen screen, boolean travel) throws IOException {
        saveScreenshot(mc, travel ? "travel-editor.png" : "cleat-editor.png");
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget) {
                require(widget.getX() >= 0 && widget.getRight() <= screen.width && widget.getY() >= 0
                        && widget.getBottom() <= screen.height, "motion editor outside viewport");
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
        require(fields.size() == (travel ? 2 : 1) && done.active, "invalid motion editor");
        for (var field : fields) {
            require(mc.font.width(field.getMessage()) < 162, "motion label overlaps text field");
        }
        var value = fields.getFirst();
        require(value.getValue()
                     .equals(travel ? "1" : "0.7"),
                "wrong settings from server");
        value.setValue(travel ? "4.01" : "0.19");
        require(!done.active, "out of bounds motion accepted");
        value.setValue(travel ? "1.25" : "0.51");
        if (travel) {
            fields.getLast()
                  .setValue("19");
            require(!done.active, "unsafe period");
            fields.getLast()
                  .setValue("80");
        }
        require(done.active, "valid motion disabled");
        done.onPress();
    }

    static void verifyMountedFrame(Minecraft mc) {
        var deck = new CourseMotionEntity(PLATE, CourseBlocks.MOVING_PLATFORM.defaultBlockState());
        deck.setLevel(mc.level);
        verifyVertices(mc, deck, 1.0 / 16);
    }

    private static void verifyModels(Minecraft mc) {
        var blocks = new ArrayList<Block>(CourseBlocks.CLEATED_RAMPS.values());
        blocks.add(CourseBlocks.CLEATED_CONVEYOR);
        blocks.add(CourseBlocks.CLEATED_WALL_CONVEYOR);
        for (var block : blocks) {
            var item = mc.getItemRenderer()
                         .getModel(new ItemStack(block), mc.level, mc.player, 0);
            require(!item.isVanillaAdapter() && item.getQuads(null, null, RandomSource.create(0))
                                                    .size() == (block instanceof RampBlock ? 25 : 26),
                    "missing cleats on item " + block);
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                ConveyorSmoke.verifyBelt(mc, state, block == CourseBlocks.CLEATED_WALL_CONVEYOR);
                if (state.getValue(ConveyorBlock.SPEED) == 2) {
                    var entity = new CourseMotionEntity(RAMP, state);
                    entity.setLevel(mc.level);
                    verifyVertices(mc, entity, 0);
                }
            }
        }
        var item = mc.getItemRenderer()
                     .getModel(new ItemStack(CourseBlocks.MOVING_PLATFORM), mc.level, mc.player, 0);
        require(item.getQuads(null, null, RandomSource.create(0))
                    .size() == 54,
                "missing moving deck item");
        verifyVertices(mc, (CourseMotionEntity) mc.level.getBlockEntity(PLATE), 0);
    }

    private static void verifyVertices(Minecraft mc, CourseMotionEntity entity, double poseDelay) {
        var renderer = mc.getBlockEntityRenderDispatcher()
                         .getRenderer(entity);
        require(renderer != null && renderer.shouldRender(entity,
                                                          Vec3.atCenterOf(PLATE)
                                                              .add(96, 0, 0))
                && renderer.shouldRenderOffScreen(entity) == (entity.motion() instanceof Travel), "motion culling");
        float fraction = .375f;
        var parts = new ArrayList<MovingPart>();
        entity.sample(mc.level.getGameTime(), fraction - poseDelay, parts::add);
        require(!parts.isEmpty(), "no visible motion");
        var vertices = new ArrayList<Vec3>();
        try (var memory = new ByteBufferBuilder(16384)) {
            var builder = new BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var pose = new PoseStack();
            renderer.render(entity, fraction, pose, layer -> builder, 0, 0);
            require(pose.clear(), "unbalanced moving block pose");
            try (var mesh = builder.buildOrThrow()) {
                var data = mesh.vertexBuffer()
                               .order(ByteOrder.nativeOrder());
                for (int i = 0; i < mesh.drawState()
                                        .vertexCount(); i++) {
                    int p = i * DefaultVertexFormat.BLOCK.getVertexSize();
                    vertices.add(new Vec3(data.getFloat(p), data.getFloat(p + 4), data.getFloat(p + 8)));
                }
            }
        }
        for (var part : parts) {
            var box = part.box();
            for (double x : new double[]{box.minX, box.maxX}) {
                for (double z : new double[]{box.minZ, box.maxZ}) {
                    double rise = (x - box.minX) * part.slopeX() + (z - box.minZ) * part.slopeZ();
                    for (double y : new double[]{box.minY, box.maxY}) {
                        require(vertices.stream()
                                        .anyMatch(v -> v.distanceToSqr(x, y + rise, z) < 1e-10),
                                "rendered edge differs from collision at " + part);
                    }
                }
            }
        }
    }
}
