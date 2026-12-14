package dev.apexduet.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.client.HeroAvatarRenderer;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.client.renderer.entity.LivingEntityRenderer")
abstract class HeroAvatarModel {
    @Redirect(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"))
    private void apexduet$submitHeroModel(SubmitNodeCollector collector, Model model, Object state,
                                             PoseStack poses, RenderType renderType, int light, int overlay,
                                             int tint, UvMapping uv, int outlineColor) {
        if (state instanceof AvatarRenderState avatar
                && HeroAvatarRenderer.submit(avatar, poses, collector, renderType, light, overlay, tint, outlineColor)) return;
        collector.submitModel(model, state, poses, renderType, light, overlay, tint, uv, outlineColor);
    }
}
