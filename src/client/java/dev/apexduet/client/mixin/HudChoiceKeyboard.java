package dev.apexduet.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.client.HudChoices;
import dev.apexduet.client.VantageClient;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class HudChoiceKeyboard {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void apexEscape(long window, int action, KeyEvent key, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (key.key() == InputConstants.KEY_ESCAPE && HudChoices.escape(mc, window, action)) { ci.cancel(); return; }
        if (action == InputConstants.PRESS && mc.options.keyJump.matches(key)) VantageClient.jumpPress(mc, window);
    }
}
