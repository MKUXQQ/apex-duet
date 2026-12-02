package dev.apexduet.hero.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.apexduet.hero.HeirloomDamage;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Player.class)
abstract class HeirloomMelee {
    // Keep the primary attack eligible even with Weakness or a zero attack damage attribute.
    @ModifyExpressionValue(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getAttributeValue(Lnet/minecraft/core/Holder;)D"))
    private double apexduet$meleeBase(double vanilla) {
        return HeirloomDamage.wielded((Player)(Object)this) ? HeirloomDamage.HIT : vanilla;
    }

    // This single direct-hit call occurs after cooldown, enchantments and the critical multiplier.
    // Vanilla still decides whether the hit connects and applies shields, armor and immunity.
    @ModifyArg(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), index = 1)
    private float apexduet$primaryHit(float vanilla) {
        return HeirloomDamage.wielded((Player)(Object)this) ? HeirloomDamage.HIT : vanilla;
    }
}
