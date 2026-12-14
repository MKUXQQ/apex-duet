package dev.apexduet.client.mixin;

import dev.apexduet.client.PathfinderCableClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class PathfinderTravel {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void apexduet$rideCable(Vec3 input, CallbackInfo ci) {
        if ((Object)this instanceof LocalPlayer player && PathfinderCableClient.travel(player)) ci.cancel();
    }

    @Inject(method = "travel", at = @At("TAIL"))
    private void apexduet$grappleConstraint(Vec3 input, CallbackInfo ci) {
        if ((Object)this instanceof LocalPlayer player) PathfinderCableClient.constrainGrapple(player);
    }
}
