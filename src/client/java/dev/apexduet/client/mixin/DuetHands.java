package dev.apexduet.client.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.client.FirstPerson;
import dev.apexduet.client.FoxBladeHands;
import dev.apexduet.client.DorsalDaggerHands;
import dev.apexduet.client.RaptorClawHands;
import dev.apexduet.client.SerpentStingHands;
import dev.apexduet.client.KunaiHands;
import dev.apexduet.client.PrismHands;
import dev.apexduet.client.GreatswordHands;
import dev.apexduet.client.RaikiriHands;
import dev.apexduet.client.ShadowHookHands;
import dev.apexduet.client.GrandSlamHands;
import dev.apexduet.client.MaggieCastHands;
import dev.apexduet.client.OctaneHands;
import dev.apexduet.client.SupplyHands;
import dev.apexduet.client.VantageHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class DuetHands {
    @Inject(method="submitHandsWithItems",at=@At("HEAD"),cancellable=true)
    private void drawAbilityCast(float partial,PoseStack poses,SubmitNodeCollector collector,
            PlayerRenderState player,FirstPersonHandsAndItemsRenderState hands,CallbackInfo ci){
        if(!hands.isScoping) OctaneHands.firstStim(player,poses,collector,partial);
        if(!hands.isScoping && (dev.apexduet.client.PathfinderNativeProps.firstPerson(player,poses,collector,partial)
                || SupplyHands.draw(player,poses,collector,partial)
                || VantageHands.draw(player,poses,collector,partial)
                || MaggieCastHands.draw(player,poses,collector,partial)))ci.cancel();
    }
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void drawDuet(PlayerRenderState player,FirstPersonHandsAndItemsRenderState hands,float partial,float pitch,
            InteractionHand hand,float swing,ItemStack stack,float height,PoseStack poses,SubmitNodeCollector collector,
            int light,CallbackInfo ci){
        if(hand!=InteractionHand.MAIN_HAND || player.avatarRenderState==null || hands.isScoping)return;
        var actual=Minecraft.getInstance().player;
        if(actual==null)return;
        if(PrismHands.ownsView(actual)||GreatswordHands.ownsView(actual)||RaikiriHands.ownsView(actual)||ShadowHookHands.ownsView(actual)){
            boolean free=actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)
                    &&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial);
            if(PrismHands.draw(player,poses,collector,light,partial,free)
                    ||GreatswordHands.draw(player,poses,collector,light,partial,free)
                    ||RaikiriHands.draw(player,poses,collector,light,partial,free)
                    ||ShadowHookHands.draw(player,poses,collector,light,partial,free))ci.cancel();
            return;
        }
        if(KunaiHands.ownsView(actual)){
            if(KunaiHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(SerpentStingHands.ownsView(actual)){
            if(SerpentStingHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(RaptorClawHands.ownsView(actual)){
            if(RaptorClawHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(DorsalDaggerHands.ownsView(actual)){
            if(DorsalDaggerHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(FoxBladeHands.sheathing(actual)||actual.getMainHandItem().is(Duet.FOX_BLADES)){
            if(FoxBladeHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(OctaneHands.firstKnife(player,poses,collector,partial,swing)){
            ci.cancel();
            return;
        }
        // The vanilla equip animation can still carry the previous slot's stack here.
        if(actual.getMainHandItem().is(Duet.GRAND_SLAM)||stack.is(Duet.GRAND_SLAM)&&actual.getMainHandItem().isEmpty()){
            GrandSlamHands.draw(player,poses,collector,light,partial,swing,height,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial),!actual.getMainHandItem().is(Duet.GRAND_SLAM));
            ci.cancel();
            return;
        }
        if(!actual.getMainHandItem().is(Duet.BLADES))return;
        FirstPerson.draw(player,poses,collector,light,partial,actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)&&!dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial));
        ci.cancel();
    }
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void skipEmptyHand(PlayerRenderState player,FirstPersonHandsAndItemsRenderState hands,float partial,float pitch,
            InteractionHand hand,float swing,ItemStack stack,float height,PoseStack poses,SubmitNodeCollector collector,
            int light,CallbackInfo ci){
        var actual=Minecraft.getInstance().player;
        if(hand==InteractionHand.OFF_HAND && (OctaneHands.replacesOffhand(partial)||dev.apexduet.client.PathfinderNativeProps.replacesOffhand(partial))){ci.cancel();return;}
        if(hand==InteractionHand.OFF_HAND && actual!=null && stack.isEmpty() && actual.getOffhandItem().isEmpty()
                && player.avatarRenderState!=null && !hands.isScoping && hands.handRenderSelection!=null
                && hands.handRenderSelection.renderMainHand
                && (FoxBladeHands.ownsView(actual)||DorsalDaggerHands.ownsView(actual)||RaptorClawHands.ownsView(actual)
                ||SerpentStingHands.ownsView(actual)||KunaiHands.ownsView(actual)||PrismHands.ownsView(actual)
                ||GreatswordHands.ownsView(actual)||RaikiriHands.ownsView(actual)||ShadowHookHands.ownsView(actual))){
            ci.cancel(); return;
        }
        if(hand==InteractionHand.OFF_HAND && actual!=null && actual.getMainHandItem().is(Duet.GRAND_SLAM)
                && actual.getOffhandItem().isEmpty() && stack.isEmpty()) {
            ci.cancel(); return;
        }
        if(hand==InteractionHand.OFF_HAND && actual!=null && actual.getMainHandItem().is(Duet.BLADES)
                && stack.isEmpty() && actual.getOffhandItem().isEmpty())ci.cancel();
    }
}
