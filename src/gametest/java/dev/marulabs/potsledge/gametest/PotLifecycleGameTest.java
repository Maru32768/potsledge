package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.PotDecorationRecipe;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.util.List;

public final class PotLifecycleGameTest implements FabricGameTest {
    @GameTest(template = EMPTY_STRUCTURE)
    public void serverMixinsAuditCleanly(GameTestHelper helper) {
        MixinEnvironment.getCurrentEnvironment()
                        .audit();
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void recipesLoadAndPotDecorationMixinReplacesOnlyPotDecoration(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = level.getRecipeManager();
        var decorationHolder = manager.byKey(PotSledge.id("pot_decoration"))
                                      .orElseThrow(() -> new AssertionError("Missing potsledge:pot_decoration"));
        helper.assertTrue(decorationHolder.value() instanceof PotDecorationRecipe,
                          "pot_decoration was not replaced by mixin");

        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            RecipeHolder.STREAM_CODEC.encode(buf, decorationHolder);
            var decoded = RecipeHolder.STREAM_CODEC.decode(buf);
            helper.assertTrue(decoded.value() instanceof PotDecorationRecipe,
                              "RecipeHolder network round-trip lost PotDecorationRecipe");
        } finally {
            buf.release();
        }

        var vanillaDye = manager.byKey(ResourceLocation.withDefaultNamespace("armor_dye"))
                                .orElseThrow(() -> new AssertionError("Missing minecraft:armor_dye"));
        helper.assertFalse(vanillaDye.value() instanceof PotDecorationRecipe, "minecraft:armor_dye must stay vanilla");

        var craftPot = CraftingInput.of(3,
                                        1,
                                        List.of(new ItemStack(Items.CAULDRON),
                                                new ItemStack(Items.STICK),
                                                new ItemStack(Items.IRON_INGOT)));
        var potRecipe = manager.getRecipeFor(RecipeType.CRAFTING, craftPot, level)
                               .orElseThrow(() -> new AssertionError("Missing potsledge:pot crafting recipe"));
        var crafted = potRecipe.value()
                               .assemble(craftPot, level.registryAccess());
        helper.assertTrue(crafted.is(PotSledge.POT_ITEM), "Crafted item must be potsledge:pot");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void potItemPlacementLifecycleAndNbt(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = level.getRecipeManager();
        var floor = new BlockPos(2, 1, 2);
        helper.setBlock(floor, Blocks.STONE);
        helper.setBlock(floor.above(2), Blocks.STONE);

        var stack = new ItemStack(PotSledge.POT_ITEM);
        for (int i = 0; i < 3; i++) {
            var input = CraftingInput.of(2, 1, List.of(stack, new ItemStack(Items.GOLD_INGOT)));
            var recipe = manager.getRecipeFor(RecipeType.CRAFTING, input, level)
                                .orElseThrow();
            stack = recipe.value()
                          .assemble(input, level.registryAccess());
        }
        var expectedDecoration = PotDecoration.of(stack);
        helper.assertValueEqual(expectedDecoration.material(), PotDecoration.Material.GOLD, "crafted material");
        helper.assertValueEqual(expectedDecoration.level(), 3, "crafted level");

        var player = TestPlayers.spawn(helper, GameType.SURVIVAL);
        player.setYRot(90f);
        var absFloor = helper.absolutePos(floor);
        var topClick = new BlockHitResult(Vec3.atBottomCenterOf(absFloor.above()), Direction.UP, absFloor, false);

        // Overhead block at floor.above(2) leaves only 1 block for a 1.61-tall body; placement must fail safely.
        var blocked = stack.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, topClick));
        helper.assertFalse(blocked.consumesAction(), "Blocked placement should fail");
        helper.assertValueEqual(stack.getCount(), 1, "Failed placement must not consume item");

        helper.setBlock(floor.above(2), Blocks.AIR);
        var placed = stack.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, topClick));
        helper.assertTrue(placed.consumesAction(), "Clear placement should succeed");
        helper.assertTrue(stack.isEmpty(), "Survival placement must consume item");

        var searchBox = new AABB(absFloor.above()).inflate(.5, 1, .5);
        var pots = level.getEntitiesOfClass(PotEntity.class, searchBox);
        helper.assertValueEqual(pots.size(), 1, "Expected one placed pot");
        var pot = pots.getFirst();
        helper.assertValueEqual(pot.decoration(), expectedDecoration, "Placed pot decoration");
        helper.assertValueEqual(Float.compare(pot.planeYaw(), 180f), 0, "West placement yaw should normalize to 180");

        // Side placement sanity check on open adjacent block.
        var sideFloor = helper.absolutePos(new BlockPos(5, 1, 2));
        helper.setBlock(new BlockPos(5, 1, 2), Blocks.STONE);
        var sideStack = new ItemStack(PotSledge.POT_ITEM);
        var sideClick = new BlockHitResult(Vec3.atCenterOf(sideFloor)
                                               .add(.5, 0, 0),
                                           Direction.EAST,
                                           sideFloor,
                                           false);
        var sidePlaced = sideStack.useOn(new UseOnContext(level,
                                                          player,
                                                          InteractionHand.MAIN_HAND,
                                                          sideStack,
                                                          sideClick));
        helper.assertTrue(sidePlaced.consumesAction(), "East side placement should succeed");

        // Riding protects the pot from breaking and activates EntityMixin/PlayerMixin hooks.
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");
        player.setShiftKeyDown(true);
        player.rideTick();
        helper.assertValueEqual(player.getVehicle(), pot, "PlayerMixin must block instant dismount");
        player.setShiftKeyDown(false);
        helper.assertFalse(pot.hurt(level.damageSources()
                                         .generic(),
                                    10f),
                           "Ridden pot must ignore damage");
        // Put suffocating stone at the rider's eye block (outside the pot box) so EntityMixin delegation is non-vacuous.
        var eyeBlock = BlockPos.containing(player.getEyePosition());
        helper.assertFalse(pot.getBoundingBox()
                              .intersects(new AABB(eyeBlock)),
                           "Eye block must sit above the pot bounding box");
        level.setBlockAndUpdate(eyeBlock, Blocks.STONE.defaultBlockState());
        try {
            helper.assertTrue(level.getBlockState(eyeBlock)
                                   .isSuffocating(level, eyeBlock),
                              "Test block must suffocate vanilla entities");
            helper.assertFalse(pot.isInWall(), "Pot itself should not be inside eye block");
            helper.assertFalse(player.isInWall(), "EntityMixin should delegate isInWall to pot");
        } finally {
            level.setBlockAndUpdate(eyeBlock, Blocks.AIR.defaultBlockState());
        }

        int genBeforeDismount = pot.generation();
        pot.setXRot(25f);
        player.stopRiding();
        helper.assertValueEqual(pot.getXRot(), 0f, "Dismount must clear lean pitch");
        helper.assertTrue(pot.generation() > genBeforeDismount, "Dismount must advance generation");

        // NBT save/load preserves decoration & yaw while clearing saved lean.
        pot.setXRot(30f);
        var tag = pot.saveWithoutId(new CompoundTag());
        var reloaded = new PotEntity(PotSledge.POT, level);
        reloaded.load(tag);
        helper.assertValueEqual(reloaded.decoration(), expectedDecoration, "Reloaded decoration");
        helper.assertValueEqual(reloaded.planeYaw(), 180f, "Reloaded yaw");
        helper.assertValueEqual(reloaded.getXRot(), 0f, "Reloaded lean pitch");

        // Double-hit breaks an empty pot and drops its decorated item.
        helper.assertTrue(pot.hurt(level.damageSources()
                                        .generic(),
                                   2f),
                          "First light hit should wobble pot");
        helper.assertTrue(pot.isAlive(), "First light hit must not break pot");
        helper.assertTrue(pot.hurt(level.damageSources()
                                        .generic(),
                                   2f),
                          "Second hit while shaking should break pot");
        helper.assertTrue(pot.isRemoved(), "Second hit must remove pot");
        var drops = level.getEntitiesOfClass(ItemEntity.class, searchBox);
        helper.assertValueEqual(drops.size(), 1, "Broken pot must drop item");
        helper.assertValueEqual(PotDecoration.of(drops.getFirst()
                                                      .getItem()),
                                expectedDecoration,
                                "Dropped pot must preserve decoration");
        helper.succeed();
    }
}
