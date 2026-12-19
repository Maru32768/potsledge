package dev.marulabs.gettingoverit.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.marulabs.gettingoverit.PotEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(HumanoidModel.class)
abstract class ArmsMixin {
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftLeg;
    @Shadow @Final public ModelPart rightLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void grip(LivingEntity entity, float walk, float amount, float age, float yaw, float pitch, CallbackInfo ci) {
        if (entity.getVehicle() instanceof PotEntity pot) {
            float angle = pot.angle(age - entity.tickCount);
            leftArm.xRot = rightArm.xRot = -(float) Math.acos(-Math.sin(angle) * .866);
            // The rider faces the camera, so the hammer's side of the plane is the rider's left, and both arms
            // reach a little forward and towards it.
            leftArm.yRot = rightArm.yRot = (float) Math.atan2(-Math.cos(angle) * .866, .5);
            leftArm.zRot = rightArm.zRot = 0;
            leftLeg.xRot = rightLeg.xRot = 0;
            leftLeg.yRot = rightLeg.yRot = 0;
            leftLeg.zRot = rightLeg.zRot = 0;
            leftLeg.y = rightLeg.y = 8;
        }
    }
}
