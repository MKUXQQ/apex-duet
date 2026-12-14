package dev.apexduet.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.client.SupplyThirdPerson;
import dev.apexduet.client.VantageAvatarHands;
import dev.apexduet.client.VantageWhistleHands;
import dev.apexduet.client.OctaneHands;
import dev.apexduet.client.KunaiThirdPerson;
import dev.apexduet.client.HeirloomThirdPerson;
import dev.apexduet.client.HeroAvatarRenderer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerItemInHandLayer.class)
abstract class SupplyHeldLayer {
    @Inject(method="submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at=@At("HEAD"),cancellable=true)
    private void apexduet$supplyInUse(AvatarRenderState state,ItemStackRenderState itemState,ItemStack item,
                                      HumanoidArm arm,PoseStack stack,SubmitNodeCollector collector,int light,CallbackInfo ci) {
        if(((RenderLayer<?,?>)(Object)this).getParentModel() instanceof HumanoidModel<?> model) {
            boolean whistle=VantageWhistleHands.heldItem(model,state,arm,stack,collector,light);
            if(SupplyThirdPerson.heldItem(model,state,arm,stack,collector,light)
                    || VantageAvatarHands.heldItem(model,state,arm,stack,collector,light) || whistle
                    || HeirloomThirdPerson.heldItem(model,state,arm,stack,collector,light)
                    || OctaneHands.heldItem(model,state,arm,stack,collector,light)
                    || KunaiThirdPerson.heldItem(model,state,arm,stack,collector,light)
                    || HeroAvatarRenderer.submitHeldItem(state,itemState,collector,arm,stack,light)) ci.cancel();
        }
    }
}
