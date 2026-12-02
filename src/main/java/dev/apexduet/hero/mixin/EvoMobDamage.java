package dev.apexduet.hero.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.apexduet.hero.Heroes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class EvoMobDamage {
    @ModifyExpressionValue(method="actuallyHurt",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float apexRecordHit(float damage,ServerLevel level,DamageSource source,float incoming) {
        return Heroes.acceptedDamage((LivingEntity)(Object)this,source,damage);
    }
}
