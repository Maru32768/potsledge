package dev.marulabs.gettingoverit;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

public final class PotItem extends Item {
    public PotItem() { super(new Properties().stacksTo(1)); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();
        var face = context.getClickedFace();
        var pos = context.getClickLocation().add(Vec3.atLowerCornerOf(face.getNormal())
                .scale(face == Direction.DOWN ? .851 : face == Direction.UP ? .001 : .376));
        var pot = new PotEntity(GettingOverIt.POT, level);
        pot.setPos(pos);
        pot.setPlane(Math.floorMod(Math.round(context.getRotation() / 90) + 3, 4) * 90 - 180);
        if (!level.noCollision(pot, pot.getBoundingBox()) || pot.bodyBlocked(pot.getBoundingBox(), 0))
            return InteractionResult.FAIL;
        if (!level.isClientSide) {
            if (!level.addFreshEntity(pot)) return InteractionResult.FAIL;
            if (player == null || !player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
