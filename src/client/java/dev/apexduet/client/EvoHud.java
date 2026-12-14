package dev.apexduet.client;

import dev.apexduet.client.HeroSelectScreen.Legend;
import dev.apexduet.hero.HeroState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class EvoHud {
    static final int WIDTH = 256, HEIGHT = 66;
    private static final int WHITE = 0xfff9f5eb;
    private static final int[] SHIELD = {0, 0xffe1e4e8, 0xff73c8ff, 0xffc384f5};

    static void draw(GuiGraphicsExtractor g, Minecraft mc, HeroState s) {
        Font f = mc.font;
        int tier = s.tier();
        Legend legend=Legend.current(s);
        g.blit(legend.plate, 0, 0, WIDTH, HEIGHT, 0, 1, 0, 1);
        fitted(g, f, Integer.toString(tier), 20, 12, 18, 1.45f, WHITE, true);
        String progress = (tier == 3 ? Component.translatable("hero.apexduet.evo_max")
                : Component.translatable("hero.apexduet.evo_next", s.remaining())).getString();
        fitted(g, f, progress, 42, 10, 113, 1.13f, WHITE, false);
        {
            if (legend==Legend.PATHFINDER) {
                pathfinderTalent(g,180,2,s.pathfinderBlue());
                pathfinderTalent(g,209,3,s.pathfinderPurple());
            } else {
                talent(g, legend.talentGlyphs, 180, 2, s.blue(), s.pendingTier());
                talent(g, legend.talentGlyphs, 209, 3, s.purple(), s.pendingTier());
            }
        }
        fitted(g, f, mc.player.getName().getString(), 97, 29, 133, 1.12f, WHITE, false);

        int cells = s.capacity() / 5;
        for (int i = 0; i < cells; i++) {
            float amount = Math.clamp(s.shield() / 5f - i, 0f, 1f);
            meter(g, 97 + i * 35, 43, 32, 7, amount, SHIELD[tier], 0xc88e9095);
        }
        float health = mc.player.getHealth() / Math.max(1f, mc.player.getMaxHealth());
        meter(g, 97, 53, 138, 8, Math.clamp(health, 0f, 1f), 0xfff7f5f2, 0xbfa7a39d);
    }

    private static void meter(GuiGraphicsExtractor g, int x, int y, int w, int h, float ratio, int fill, int edge) {
        int full = Math.round((w - 2) * ratio);
        for (int j = 0; j < h; j++) {
            int left = x + (h - 1 - j) / 3;
            if (j == 0 || j == h - 1) {
                g.fill(left, y + j, left + w, y + j + 1, edge);
            } else {
                g.fill(left, y + j, left + w, y + j + 1, 0xee36383d);
                if (full > 0) g.fill(left + 1, y + j, left + 1 + full, y + j + 1, fill);
            }
        }
    }

    private static void talent(GuiGraphicsExtractor g, Identifier glyphs, int center, int tier, int picked, int pending) {
        int glyph = picked == 0 ? (tier == pending ? tier - 1 : 0) : (tier == 2 ? 2 : 4) + picked;
        g.blit(glyphs, center - 8, 6, center + 8, 22, glyph / 7f, (glyph + 1) / 7f, 0, 1);
    }

    private static void pathfinderTalent(GuiGraphicsExtractor g,int center,int tier,int choice) {
        if (choice==0) return;
        String icon=tier==2
                ? choice==1?"pathfinder_field_research":"pathfinder_ringmaster"
                : choice==1?"pathfinder_landing_gear":"pathfinder_feeling_zippy";
        PathfinderGameIcons.draw(g,icon.substring("pathfinder_".length()),center-8,6,16);
    }

    static void fitted(GuiGraphicsExtractor g, Font font, String value, int x, int y,
                       int available, float preferred, int color, boolean center) {
        float scale = Math.clamp(available / (float)Math.max(1, font.width(value)), .72f, preferred);
        String text = font.plainSubstrByWidth(value, (int)(available / scale));
        g.pose().pushMatrix();
        g.pose().translate(center ? x - font.width(text) * scale * .5f : x, y);
        g.pose().scale(scale, scale);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private EvoHud() {}
}
