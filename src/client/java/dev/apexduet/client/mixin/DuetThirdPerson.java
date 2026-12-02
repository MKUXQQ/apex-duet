package dev.apexduet.client.mixin;

import dev.apexduet.Duet;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ArmedEntityRenderState.class)
abstract class DuetThirdPerson {
    @Inject(method="extractArmedEntityRenderState",at=@At("TAIL"))
    private static void pairedBlade(LivingEntity entity,ArmedEntityRenderState state,ItemModelResolver models,float partial,CallbackInfo ci){
        var main=entity.getMainHandItem();
        if(!(entity instanceof Player)||!(main.is(Duet.BLADES)||main.is(Duet.FOX_BLADES))||!entity.getOffhandItem().isEmpty())return;
        var support=state.mainArm.getOpposite();
        var display=support==HumanoidArm.LEFT?ItemDisplayContext.THIRD_PERSON_LEFT_HAND:ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        var stack=state.getMainHandItemStack();
        if(support==HumanoidArm.LEFT)state.leftHandItemStack=stack;
        else state.rightHandItemStack=stack;
        models.updateForLiving(support==HumanoidArm.LEFT?state.leftHandItemState:state.rightHandItemState,stack,display,entity);
    }
}
