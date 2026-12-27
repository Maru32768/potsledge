package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class PotItem extends Item {
    public PotItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var decoration = PotDecoration.of(stack);
        if (decoration.level() == 0) {
            lines.add(Component.translatable("item.potsledge.pot.decoration_hint")
                               .withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.translatable("item.potsledge.pot.decoration",
                                             decoration.material().item.getDescription(),
                                             decoration.level(),
                                             PotDecoration.MAX_LEVEL)
                               .withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();
        var face = context.getClickedFace();
        var pos = context.getClickLocation()
                         .add(Vec3.atLowerCornerOf(face.getNormal())
                                  .scale(face == Direction.DOWN ? .851 : face == Direction.UP ? .001 : .376));
        var pot = new PotEntity(PotSledge.POT, level);
        pot.setPos(pos);
        pot.setPlane(placementYaw(context.getRotation()));
        if (!level.noCollision(pot, pot.getBoundingBox()) || pot.bodyBlocked(pot.getBoundingBox(), 0)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            pot.setDecoration(PotDecoration.of(context.getItemInHand()));
            if (!level.addFreshEntity(pot)) {
                return InteractionResult.FAIL;
            }
            if (player == null || !player.getAbilities().instabuild) {
                context.getItemInHand()
                       .shrink(1);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    static float placementYaw(float playerRotation) {
        return (float) PotPhysicsState.normalizeYaw(Math.floorMod(Math.round(playerRotation / 90) + 3, 4) * 90 - 180);
    }
}
