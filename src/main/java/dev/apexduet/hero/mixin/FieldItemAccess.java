package dev.apexduet.hero.mixin;

import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.ItemDisplay.class)
public interface FieldItemAccess {
    @Invoker("setItemStack") void apexduet$stack(ItemStack stack);
    @Invoker("setItemTransform") void apexduet$context(ItemDisplayContext context);
}
