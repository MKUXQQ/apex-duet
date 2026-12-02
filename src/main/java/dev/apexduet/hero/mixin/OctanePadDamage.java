package dev.apexduet.hero.mixin;
import dev.apexduet.hero.OctanePadField;
import net.minecraft.world.entity.Interaction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Interaction.class)
abstract class OctanePadDamage {
    @Inject(method="hurtServer",at=@At("HEAD"),cancellable=true)
    private void apexduet$padDamage(ServerLevel level,DamageSource source,float amount,CallbackInfoReturnable<Boolean> cb){
        if((Object)this instanceof OctanePadField.Target t)cb.setReturnValue(t.hit(amount));
    }
}
