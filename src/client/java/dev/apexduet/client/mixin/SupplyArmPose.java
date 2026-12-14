package dev.apexduet.client.mixin;

import dev.apexduet.client.SupplyThirdPerson;
import dev.apexduet.client.VantageAvatarHands;
import dev.apexduet.client.VantageWhistleHands;
import dev.apexduet.client.OctaneHands;
import dev.apexduet.client.KunaiThirdPerson;
import dev.apexduet.client.HeirloomThirdPerson;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class SupplyArmPose {
    @Inject(method="setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",at=@At("TAIL"))
    private void apexduet$supplyArms(HumanoidRenderState state,CallbackInfo ci) {
        if(state instanceof AvatarRenderState avatar) {
            var model=(HumanoidModel<?>)(Object)this;
            SupplyThirdPerson.poseArms(model,avatar);
            VantageAvatarHands.poseArms(model,avatar);
            VantageWhistleHands.poseArms(model,avatar);
            OctaneHands.poseArms(model,avatar);
            KunaiThirdPerson.poseArms(model,avatar);
            HeirloomThirdPerson.poseArms(model,avatar);
        }
    }
}
