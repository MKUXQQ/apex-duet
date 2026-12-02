package dev.apexduet.hero.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.apexduet.hero.Heroes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class EvoPlayerDamage {
    @ModifyExpressionValue(method="actuallyHurt",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float apexShield(float damage,ServerLevel level,DamageSource source,float incoming) {
        return Heroes.acceptedDamage((Player)(Object)this,source,damage);
    }
}
