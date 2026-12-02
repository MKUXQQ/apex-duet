package dev.apexduet.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.client.HudChoices;
import dev.apexduet.client.VantageClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class HudChoiceMouse {
    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void apexMove(long window, double x, double y, double dx, double dy, CallbackInfo ci) {
        if (HudChoices.move(Minecraft.getInstance(), window, dx, dy)) ci.cancel();
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void apexClick(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (HudChoices.button(mc, window, button.button(), action)) { ci.cancel(); return; }
        if (action == InputConstants.PRESS && mc.options.keyJump.matches(InputConstants.Type.MOUSE.getOrCreate(button.button())))
            VantageClient.jumpPress(mc, window);
    }
}
