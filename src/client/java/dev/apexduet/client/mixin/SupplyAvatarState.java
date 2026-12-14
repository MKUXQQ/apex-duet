package dev.apexduet.client.mixin;

import dev.apexduet.client.SupplyThirdPerson;
import dev.apexduet.client.VantageAvatarHands;
import dev.apexduet.client.VantageWhistleHands;
import dev.apexduet.client.OctaneHands;
import dev.apexduet.client.HeroDemoActionClient;
import dev.apexduet.client.KunaiThirdPerson;
import dev.apexduet.client.HeirloomThirdPerson;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class SupplyAvatarState {
    @Inject(method="extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at=@At("TAIL"))
    private void apexduet$extractSupply(Avatar avatar, AvatarRenderState state, float partial, CallbackInfo ci) {
        SupplyThirdPerson.extract(avatar, state, partial);
        VantageAvatarHands.extract(avatar, state, partial);
        VantageWhistleHands.extract(avatar,state,partial);
        OctaneHands.extract(avatar,state,partial);
        HeroDemoActionClient.extract(avatar,state,partial);
        KunaiThirdPerson.extract(avatar,state,partial);
        HeirloomThirdPerson.extract(avatar,state,partial);
    }
}
