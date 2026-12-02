package dev.apexduet.hero.mixin;

import dev.apexduet.hero.SupplyReserve;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
abstract class SupplyUseInterruptions {
    @Inject(method="setSelectedSlot",at=@At("HEAD"))
    private void apexduet$switchSlot(int slot, CallbackInfo ci) {
        var inventory = (Inventory)(Object)this;
        if (slot != inventory.getSelectedSlot() && Inventory.isHotbarSlot(slot)
                && inventory.player instanceof ServerPlayer player && SupplyReserve.active(player) != null)
            SupplyReserve.cancel(player);
    }

    @Inject(method="removeFromSelected",at=@At("RETURN"))
    private void apexduet$drop(boolean all, CallbackInfoReturnable<ItemStack> ci) {
        if (!ci.getReturnValue().isEmpty() && ((Inventory)(Object)this).player instanceof ServerPlayer player
                && SupplyReserve.active(player) != null) SupplyReserve.cancel(player);
    }
}
