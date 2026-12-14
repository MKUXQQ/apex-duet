package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.client.HeroSelectScreen.Legend;
import dev.apexduet.hero.Heroes;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

final class PerkBannerHud {
    private static final Identifier WINGS = Duet.id("textures/gui/perk_wings.png");
    private static final Identifier BADGES = Duet.id("textures/gui/perk_badges.png");
    private static final int WIDTH = 440, HEIGHT = 72, TEXT_WIDTH = 132;

    static void draw(GuiGraphicsExtractor g, Minecraft mc, int tier, int side) {
        if ((tier != 2 && tier != 3) || mc.player==null) return;
        Legend legend = Legend.current(Heroes.state(mc.player));
        if (legend==null || legend.perks.length==0) return;
        int row = tier - 2, choice = Integer.signum(side);
        float scale = Math.min(.42f * g.guiWidth() / WIDTH, .17f * g.guiHeight() / HEIGHT);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((g.guiWidth() - WIDTH * scale) * .5f, g.guiHeight() * .05f);
        pose.scale(scale, scale);

        int left = choice == -1 ? 2 : row, right = choice == 1 ? 2 : row;
        g.blit(WINGS, 0, 0, 220, HEIGHT, 0, 1, left / 3f, (left + 1) / 3f);
        g.blit(WINGS, 220, 0, WIDTH, HEIGHT, 1, 0, right / 3f, (right + 1) / 3f);
        int badge = choice < 0 ? 1 : choice > 0 ? 2 : 0;
        g.blit(BADGES, 176, 0, 264, HEIGHT, badge / 3f, (badge + 1) / 3f, row * .5f, (row + 1) * .5f);
        EvoHud.fitted(g, mc.font, Component.translatable("hero.apexduet.perk_level", tier).getString(),
                220, 7, 53, 1.42f, 0xfff5f9fc, true);

        for (int i = 0; i < 2; i++) {
            int index = row * 2 + i, x = i == 0 ? 149 : 258;
            legend.perkIcon(g,index,x,19,33);
            text(g, mc.font, legend.perks[index], i == 0);
        }
        pose.popMatrix();
    }

    private static void text(GuiGraphicsExtractor g, Font f, String perk, boolean left) {
        String key = "hero.apexduet." + perk;
        var name = Component.translatable(key).getVisualOrderText();
        var desc = Component.translatable(key + ".brief");
        float heading = Math.min(1.6f, (float)TEXT_WIDTH / Math.max(1, f.width(name)));
        float body = 1.15f;
        List<FormattedCharSequence> lines = f.split(desc, (int)(TEXT_WIDTH / body));
        if (lines.size() > 3) {
            body = .95f;
            lines = f.split(desc, (int)(TEXT_WIDTH / body));
        }
        float x = left ? 140 : 300;
        float advance = (f.lineHeight + 1) * body;
        float y = (HEIGHT - (f.lineHeight * heading + 3 + lines.size() * advance)) * .5f + 1;
        line(g, f, name, x, y, heading, left, 0xffffffff);
        y += f.lineHeight * heading + 3;
        for (var value : lines) {
            line(g, f, value, x, y, body, left, 0xffe4ecf1);
            y += advance;
        }
    }

    private static void line(GuiGraphicsExtractor g, Font f, FormattedCharSequence s,
                             float x, float y, float scale, boolean rightAligned, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(rightAligned ? x - f.width(s) * scale : x, y);
        pose.scale(scale, scale);
        g.text(f, s, 0, 0, color, true);
        pose.popMatrix();
    }

    private PerkBannerHud() {}
}
