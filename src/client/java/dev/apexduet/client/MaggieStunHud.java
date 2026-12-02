package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.MaggieStun;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class MaggieStunHud {
    private static final Identifier EDGES = Duet.id("textures/gui/concussion.png");
    private static final Identifier FOCUS = Duet.id("concussion_focus");

    public static void appendPass(GameRenderer game) {
        var player=Minecraft.getInstance().player;
        if (player!=null && player.isAlive() && MaggieStun.active(player)) {
            var passes=game.getRequestedPostEffects();
            if (!passes.contains(FOCUS)) passes.add(FOCUS);
        }
    }

    public static void init() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Duet.id("concussion_edges"), (g, dt) -> {
            var player = Minecraft.getInstance().player;
            if (player == null || !player.isAlive()) return;
            var effect = player.getEffect(MaggieStun.EFFECT);
            if (effect == null) return;
            float remaining = effect.getDuration() - dt.getGameTimeDeltaPartialTick(false);
            float age = Math.max(0, MaggieStun.TICKS - remaining);
            float weight = smooth(remaining / 14f) * (.79f + .17f * (float)Math.exp(-age * .064f));
            int tint = Math.round(255 * weight) << 24 | 0xffffff;
            g.blit(RenderPipelines.GUI_TEXTURED, EDGES, 0, 0, 0, 0, g.guiWidth(), g.guiHeight(),
                    128, 128, 128, 128, tint);
        });
    }
    private static float smooth(float t) {
        t=Math.clamp(t,0f,1f);
        return t*t*(3-2*t);
    }
    private MaggieStunHud() {}
}
