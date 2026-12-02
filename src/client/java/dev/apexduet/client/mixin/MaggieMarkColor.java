package dev.apexduet.client.mixin;

import dev.apexduet.client.MaggieClientMarks;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class MaggieMarkColor {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void maggieLocalColor(Entity target, EntityRenderState state, float partial, CallbackInfo ci) {
        if (MaggieClientMarks.visible(target)) state.outlineColor = MaggieClientMarks.COLOR;
    }
}
