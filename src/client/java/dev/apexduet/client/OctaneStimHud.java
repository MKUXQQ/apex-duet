package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.OctaneAbilities;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;

final class OctaneStimHud {
    static void init() {
        var edges = Duet.id("textures/gui/octane_stim_edges.png");
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Duet.id("octane_stim_edges"), (g, dt) -> {
            var mc = Minecraft.getInstance();
            var player = mc.player;
            if (player == null || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()
                    || !player.isAlive() || player.isSpectator() || !Heroes.state(player).octane()) return;
            var state = OctaneAbilities.state(player);
            if (state.stimUntil() == 0) return;
            long tick = player.level().getGameTime();
            float partial = dt.getGameTimeDeltaPartialTick(false);
            float age = tick - (state.stimReady() - OctaneAbilities.STIM_COOLDOWN) + partial;
            float left = state.stimUntil() - tick - partial;
            int alpha = Math.round(255 * strength(age, left, state.surgeUntil() != 0));
            if (alpha == 0) return;
            g.blit(RenderPipelines.GUI_TEXTURED, edges, 0, 0, 0, 0, g.guiWidth(), g.guiHeight(),
                    384, 216, 384, 216, (alpha << 24) | 0xffffff);
        });
    }

    // The first green pulse follows the injection. A second dose retains the first dose's glow
    // while the stronger pulse arrives. Both return smoothly to clear before the effect ends.
    static float strength(float age, float left, boolean surge) {
        if (age < 0 || left <= 0) return 0;
        float contact = smooth((age - (surge ? 6 : 5)) / 4f);
        float pulse = contact * (1 - smooth((age - (surge ? 12 : 10)) / 9f));
        float sustain = surge ? .31f + .13f * contact : .31f * contact;
        return (sustain + (surge ? .43f : .34f) * pulse) * smooth(left / 12f);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0f, 1f);
        return t * t * (3f - 2f * t);
    }
    private OctaneStimHud() {}
}
