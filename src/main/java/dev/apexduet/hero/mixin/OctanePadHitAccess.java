package dev.apexduet.hero.mixin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import net.minecraft.world.entity.Interaction;
@Mixin(Interaction.class)
public interface OctanePadHitAccess {
    @Invoker("setWidth") void apexduet$width(float size);
    @Invoker("setHeight") void apexduet$height(float size);
}
