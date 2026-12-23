package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.marulabs.potsledge.TestBlocks.blocks;
import static org.junit.jupiter.api.Assertions.*;

class ButtonCollisionTest {
    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static List<Box> terrain(PotPhysicsState s, BlockState button, BlockPos support) {
        var level = blocks(Map.of(BlockPos.ZERO, button, support, Blocks.STONE.defaultBlockState()));
        var boxes = new ArrayList<Box>();
        for (var pos : List.of(BlockPos.ZERO, support)) {
            LevelCollisionAdapter.sliceBlock(level,
                                             CollisionContext.empty(),
                                             pos,
                                             level.getBlockState(pos),
                                             s.plane,
                                             s.originX,
                                             s.originZ,
                                             Surface.BASE,
                                             (box, slice) -> boxes.add(slice));
        }
        return boxes;
    }

    @Test
    void headStopsAtTheButtonAndReportsItsStateInsteadOfTheBackingWall() {
        for (boolean pressed : new boolean[]{false, true}) {
            var button = Blocks.OAK_BUTTON.defaultBlockState()
                                          .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                          .setValue(ButtonBlock.FACING, Direction.EAST)
                                          .setValue(ButtonBlock.POWERED, pressed);
            double front = pressed ? .0625 : .125;
            var s = new PotPhysicsState(1.5, .5 - PotPhysicsState.SHOULDER, .5, 0);
            s.setHeadOffset(front + PotPhysicsState.HEAD - s.x(), 0);
            s.aim(s.headRelU(), s.headRelV());
            s.vu = -12;
            var impact = HammerPhysics.substep(s,
                                               terrain(s, button, BlockPos.ZERO.west()),
                                               0,
                                               0,
                                               PhysicsParams.DEFAULT);
            assertEquals(Block.getId(button), impact.strikeBlock());
            assertTrue(impact.speed() >= PotEntity.STRIKE);
            assertEquals(front, s.originX + s.headU() - PotPhysicsState.HEAD, 1e-6);
        }
    }

    @Test
    void aPotCanRestOnTheLipOfAWallButtonUntilItRetracts() {
        var button = Blocks.STONE_BUTTON.defaultBlockState()
                                        .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                        .setValue(ButtonBlock.FACING, Direction.EAST);
        var s = new PotPhysicsState(PotPhysicsState.WIDTH / 2 + 1.5 / 16, .625, .5, 0);
        s.setHeadOffset(0, 1);
        s.aim(0, 1);
        s.vv = -2;
        var full = terrain(s, button, BlockPos.ZERO.west());
        HammerPhysics.substep(s, full, 0, 0, PhysicsParams.DEFAULT);
        assertEquals(.625, s.v, 1e-6);
        var pressed = terrain(s, button.setValue(ButtonBlock.POWERED, true), BlockPos.ZERO.west());
        for (int i = 0; i < 20; i++) {
            HammerPhysics.substep(s, pressed, 0, 0, PhysicsParams.DEFAULT);
        }
        assertTrue(s.v < .615);
    }

    @Test
    void potFollowsAFloorButtonDownAndBackUp() {
        var released = Blocks.STONE_BUTTON.defaultBlockState()
                                          .setValue(ButtonBlock.FACE, AttachFace.FLOOR);
        var s = new PotPhysicsState(.5, 1.5, .5, 0);
        s.setHeadOffset(0, 1);
        s.aim(0, 1);
        for (boolean pressed : new boolean[]{false, true, false}) {
            var button = released.setValue(ButtonBlock.POWERED, pressed);
            var boxes = terrain(s, button, BlockPos.ZERO.below());
            for (int i = 0; i < 240; i++) {
                HammerPhysics.substep(s, boxes, 0, 0, PhysicsParams.DEFAULT);
            }
            assertEquals(pressed ? .0625 : .125, s.v, 1e-6);
            assertEquals(0, s.vv, 1e-6);
        }
    }

    @Test
    void emptyPotRidesAReleasingFloorButtonWithoutArmingALeverTakeoff() {
        var floor = Blocks.POLISHED_BLACKSTONE_BUTTON.defaultBlockState()
                                                     .setValue(ButtonBlock.FACE, AttachFace.FLOOR);
        var feet = new Vec3(.5, .0625, .5);
        for (boolean pressed : new boolean[]{true, false}) {
            var level = blocks(Map.of(BlockPos.ZERO, floor.setValue(ButtonBlock.POWERED, pressed)));
            var support = SwitchSupport.below(level, pos -> true, feet, .04);
            assertEquals(pressed ? .0625 : .125, support.height(), 1e-6);
            assertFalse(support.raisedHandle());
            assertNull(SwitchSupport.below(level, pos -> false, feet, .04));
        }
    }
}
