package dev.apexduet.hero.mixin;

import com.mojang.math.Transformation;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface FieldDisplayAccess {
    @Invoker("setTransformation") void apexduet$transform(Transformation transformation);
    @Invoker("setTransformationInterpolationDuration") void apexduet$lerp(int ticks);
    @Invoker("setTransformationInterpolationDelay") void apexduet$start(int delay);
    @Invoker("setPosRotInterpolationDuration") void apexduet$movementLerp(int ticks);
    @Invoker("setBrightnessOverride") void apexduet$brightness(Brightness brightness);
}
