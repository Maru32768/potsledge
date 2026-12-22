package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.client.RiderLook;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class ArmsMixin {
    @Shadow
    @Final
    public ModelPart head;
    @Shadow
    @Final
    public ModelPart hat;
    @Shadow
    @Final
    public ModelPart body;
    @Shadow
    @Final
    public ModelPart leftArm;
    @Shadow
    @Final
    public ModelPart rightArm;
    @Shadow
    @Final
    public ModelPart leftLeg;
    @Shadow
    @Final
    public ModelPart rightLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void grip(LivingEntity entity,
                      float walk,
                      float amount,
                      float age,
                      float yaw,
                      float pitch,
                      CallbackInfo ci) {
        if (entity.getVehicle() instanceof PotEntity pot) {
            float partial = age - entity.tickCount;
            float angle = pot.angle(partial), tilt = pot.tilt(partial);
            double eyeHeight = (BASE_Y - head.y + 4) * MODEL_SCALE / 16;
            var look = RiderLook.atHammer(angle, pot.length(partial), tilt, eyeHeight);
            head.yRot = look.yaw();
            head.xRot = look.pitch();
            leftArm.xRot = rightArm.xRot = -(float) Math.acos(-Math.sin(angle) * .866);
            // The rider faces the camera, so the hammer's side of the plane is the rider's left, and both arms
            // reach a little forward and towards it.
            leftArm.yRot = rightArm.yRot = (float) Math.atan2(-Math.cos(angle) * .866, .5);
            leftArm.zRot = rightArm.zRot = 0;
            leftLeg.xRot = rightLeg.xRot = 0;
            leftLeg.yRot = rightLeg.yRot = 0;
            leftLeg.zRot = rightLeg.zRot = 0;
            leftLeg.y = rightLeg.y = 8;
            potsledge$lean(tilt);
        } else if (potsledge$leaning) {
            // The model is shared by every player, and vanilla resets everything a lean moves but these.
            potsledge$leaning = false;
            for (ModelPart part : new ModelPart[]{head, body, leftLeg, rightLeg}) {
                part.x = part.getInitialPose().x;
            }
            head.zRot = body.zRot = 0;
            hat.copyFrom(head);
        }
    }

    @Unique
    private boolean potsledge$leaning;
    // The middle of the pot's base in the model's units (sixteenths of a block, y down): the rider sits .18
    // below the pot's origin and is drawn at 15/16 of its size.
    @Unique
    private static final float MODEL_SCALE = .9375f;
    @Unique
    private static final float BASE_Y = 16 * (1.501f - .18f / MODEL_SCALE);

    // Turns the rider about the pot's base, in the plane: the model's +x is the plane's +u.
    @Unique
    private void potsledge$lean(float tilt) {
        potsledge$leaning = tilt != 0;
        float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
        for (ModelPart part : new ModelPart[]{head, body, leftArm, rightArm, leftLeg, rightLeg}) {
            // Vanilla sets every height each frame but leaves these sideways places alone, so only the
            // heights can be read back without the lean piling up.
            float x = part.getInitialPose().x, y = part.y - BASE_Y;
            part.x = x * cos - y * sin;
            part.y = BASE_Y + x * sin + y * cos;
            // The arms hold the shaft, which keeps its angle in the world: only their roots lean.
            if (part != leftArm && part != rightArm) {
                part.zRot = tilt;
            }
        }
        hat.copyFrom(head);
    }
}
