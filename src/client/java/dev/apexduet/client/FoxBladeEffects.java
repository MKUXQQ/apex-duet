package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import static dev.apexduet.client.FoxBladeMotion.Clip;

/** Routes fox-blade aura and swing effects through animated video-shaped textures. */
final class FoxBladeEffects {
    static void trail(PoseStack stack, SubmitNodeCollector out, Clip clip,
                      boolean right, float time) {
        trail(stack, out, clip, right, time, false);
    }

    static void trail(PoseStack stack, SubmitNodeCollector out, Clip clip,
                      boolean right, float time, boolean litDraw) {
        if (clip == Clip.SHEATHE || clip == Clip.IDLE
                || clip == Clip.SLASH_RIGHT && !right
                || clip == Clip.SLASH_LEFT && right
                || clip == Clip.COMBO_FINISH && !right) return;
        FoxBladeTextureFx.trail(stack, out, clip, right, time,
                FoxBladeHands.bladeHistory(right));
    }

    static void aura(PoseStack stack, SubmitNodeCollector out, Clip clip,
                     boolean right, float time) {
        aura(stack, out, clip, right, time, false);
    }

    static void aura(PoseStack stack, SubmitNodeCollector out, Clip clip,
                     boolean right, float time, boolean litDraw) {
        FoxBladeTextureFx.aura(stack, out, clip, right, time, litDraw);
    }

    private FoxBladeEffects() {}
}
