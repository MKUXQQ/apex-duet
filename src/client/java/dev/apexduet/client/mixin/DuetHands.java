package dev.apexduet.client.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.client.FirstPerson;
import dev.apexduet.client.FoxBladeHands;
import dev.apexduet.client.DorsalDaggerHands;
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
        if(!hands.isScoping && (SupplyHands.draw(player,poses,collector,partial)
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
        if(DorsalDaggerHands.ownsView(actual)){
            if(DorsalDaggerHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(FoxBladeHands.sheathing(actual)||actual.getMainHandItem().is(Duet.FOX_BLADES)){
            if(FoxBladeHands.draw(player,poses,collector,light,partial,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial)))ci.cancel();
            return;
        }
        if(OctaneHands.firstKnife(player,poses,collector,partial,swing)){
            ci.cancel();
            return;
        }
        if(stack.is(Duet.GRAND_SLAM)){
            GrandSlamHands.draw(player,poses,collector,light,partial,swing,height,
                    actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial),!actual.getMainHandItem().is(Duet.GRAND_SLAM));
            ci.cancel();
            return;
        }
        if(!stack.is(Duet.BLADES)||!actual.getMainHandItem().is(Duet.BLADES))return;
        FirstPerson.draw(player,poses,collector,light,partial,actual.getOffhandItem().isEmpty()&&!OctaneHands.replacesOffhand(partial));
        ci.cancel();
    }
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void skipEmptyHand(PlayerRenderState player,FirstPersonHandsAndItemsRenderState hands,float partial,float pitch,
            InteractionHand hand,float swing,ItemStack stack,float height,PoseStack poses,SubmitNodeCollector collector,
            int light,CallbackInfo ci){
        var actual=Minecraft.getInstance().player;
        if(hand==InteractionHand.OFF_HAND && OctaneHands.replacesOffhand(partial)){ci.cancel();return;}
        if(hand==InteractionHand.OFF_HAND && actual!=null && stack.isEmpty() && actual.getOffhandItem().isEmpty()
                && player.avatarRenderState!=null && !hands.isScoping && hands.handRenderSelection!=null
                && hands.handRenderSelection.renderMainHand
                && (FoxBladeHands.ownsView(actual)||DorsalDaggerHands.ownsView(actual))){
            ci.cancel(); return;
        }
        if(hand==InteractionHand.OFF_HAND && actual!=null && actual.getMainHandItem().is(Duet.GRAND_SLAM)
                && hands.mainHandItem.is(Duet.GRAND_SLAM) && actual.getOffhandItem().isEmpty() && stack.isEmpty()) {
            ci.cancel(); return;
        }
        if(hand==InteractionHand.OFF_HAND && actual!=null && actual.getMainHandItem().is(Duet.BLADES)
                && hands.mainHandItem.is(Duet.BLADES) && stack.isEmpty() && actual.getOffhandItem().isEmpty())ci.cancel();
    }
}
