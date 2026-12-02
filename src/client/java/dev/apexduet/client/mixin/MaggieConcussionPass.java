package dev.apexduet.client.mixin;

import dev.apexduet.client.MaggieStunHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class MaggieConcussionPass {
    @Inject(method="update",at=@At("TAIL"))
    private void apexduet$appendConcussionPass(DeltaTracker delta,CallbackInfo ci) {
        MaggieStunHud.appendPass((GameRenderer)(Object)this);
    }
}
