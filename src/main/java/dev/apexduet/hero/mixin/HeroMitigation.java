package dev.apexduet.hero.mixin;

import dev.apexduet.hero.Heroes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class HeroMitigation {
    @Inject(method="getDamageAfterMagicAbsorb",at=@At("RETURN"),cancellable=true)
    private void apexMitigate(DamageSource source,float incoming,CallbackInfoReturnable<Float> ci) {
        float factor=Heroes.damageFactor((LivingEntity)(Object)this,source);
        if (factor!=1f) ci.setReturnValue(ci.getReturnValueF()*factor);
    }
}
