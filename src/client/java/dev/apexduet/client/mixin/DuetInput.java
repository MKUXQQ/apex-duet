package dev.apexduet.client.mixin;
import dev.apexduet.client.DuetClient;
import dev.apexduet.client.HeroClient;
import dev.apexduet.client.FoxBladeHands;
import dev.apexduet.client.VantageClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class DuetInput {
    @Inject(method="handleKeybinds",at=@At("HEAD"))
    private void inspectBeforeSwap(CallbackInfo ci){DuetClient.input((Minecraft)(Object)this);}

    @Inject(method="startUseItem",at=@At("HEAD"),cancellable=true)
    private void cancelDrillAim(CallbackInfo ci){
        var mc=(Minecraft)(Object)this;
        if(HeroClient.blockUse()||FoxBladeHands.heavy(mc)||dev.apexduet.client.RaikiriHands.heavy(mc)
                ||dev.apexduet.client.ShadowHookHands.heavy(mc)||dev.apexduet.client.PrismHands.heavy(mc))ci.cancel();
    }
    @Inject(method="startAttack",at=@At("HEAD"),cancellable=true)
    private void vantageFire(CallbackInfoReturnable<Boolean> cir) {
        if (VantageClient.attack((Minecraft)(Object)this)) cir.setReturnValue(false);
    }
    @Inject(method="startAttack",at=@At(value="INVOKE",target="Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"),require=1,allow=1)
    private void foxLightAttack(CallbackInfoReturnable<Boolean> cir){
        var mc=(Minecraft)(Object)this;
        FoxBladeHands.light(mc);
        dev.apexduet.client.RaptorClawHands.attack(mc);
        dev.apexduet.client.DorsalDaggerHands.light(mc);
        dev.apexduet.client.SerpentStingHands.attack(mc);
        dev.apexduet.client.KunaiHands.attack(mc);
        dev.apexduet.client.PrismHands.attack(mc);
        dev.apexduet.client.GreatswordHands.attack(mc);
        dev.apexduet.client.RaikiriHands.attack(mc);
        dev.apexduet.client.ShadowHookHands.attack(mc);
    }
    @Inject(method="continueAttack",at=@At("HEAD"),cancellable=true)
    private void vantageBlockMining(boolean held,CallbackInfo ci) {
        if (held && VantageClient.blockAttack()) ci.cancel();
    }
}
