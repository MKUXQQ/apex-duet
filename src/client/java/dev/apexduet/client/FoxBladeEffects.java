package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import static dev.apexduet.client.FoxBladeMotion.Clip;

/** Single textured pass for the reference-matched blade surfaces and motion trails. */
final class FoxBladeEffects {
    private static float clock() {
        var mc = Minecraft.getInstance();
        return mc.level == null ? 0 : (mc.level.getGameTime()
                + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)) * .05f;
    }

    static void trail(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right, float time) {
        trail(stack, out, clip, right, time, FoxBladeHands.bladeHistory(right));
    }

    static void trail(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right,
                      float time, FoxBladeVfx.Wrist history) {
        FoxBladeTextureFx.trail(stack, out, clip, right, time, history);
    }

    static void aura(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right, float time) {
        aura(stack, out, clip, right, time, false);
    }

    static void aura(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right,
                     float time, boolean litDraw) {
        float phase = clip == Clip.IDLE ? clock() : time;
        FoxBladeTextureFx.aura(stack, out, clip, right, phase, litDraw);
    }

    private FoxBladeEffects() {}
}
