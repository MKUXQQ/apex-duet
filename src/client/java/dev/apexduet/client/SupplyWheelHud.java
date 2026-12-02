package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyItem.Kind;
import java.math.BigInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class SupplyWheelHud {
    private static final Identifier RING = Duet.id("textures/gui/supply_wheel.png");
    private static final Identifier ACTIVE = Duet.id("textures/gui/supply_wheel_hot.png");
    private static final Identifier ICONS = Duet.id("textures/gui/supply_wheel_icons.png");
    private static final Kind[] KINDS = {Kind.SHIELD_BATTERY, Kind.MED_KIT, Kind.SYRINGE, Kind.SHIELD_CELL};
    private static final int[] X = {0, 76, 0, -76}, Y = {-75, 0, 75, 0};
    private static final int[] ICON_SIZE = {38, 39, 35, 31};
    private static final int WHITE = 0xfffffbef, AMBER = 0xffffd69a;
    static Kind kind(int sector) { return KINDS[sector]; }

    static boolean available(int sector) {
        return sector >= 0 && sector < KINDS.length && SupplyReserveClient.count(kind(sector)).signum() > 0;
    }

    static void draw(GuiGraphicsExtractor g, Minecraft mc, int sector) {
        if (mc.player == null || mc.level == null) return;
        if (!available(sector)) sector = -1;
        float scale = Math.min(g.guiWidth(), g.guiHeight()) / 505f;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(g.guiWidth() * .5f, g.guiHeight() * .5f);
        pose.scale(scale, scale);
        g.blit(RING, -112, -112, 112, 112, 0, 1, 0, 1);
        if (sector >= 0) {
            pose.pushMatrix();
            pose.rotate((float)(Math.PI * .5) * sector);
            g.blit(ACTIVE, -112, -112, 112, 112, 0, 1, 0, 1);
            pose.popMatrix();
        }
        Font f = mc.font;
        boolean stocked = false;
        for (int i = 0; i < 4; i++) {
            BigInteger amount = SupplyReserveClient.count(kind(i));
            if (amount.signum() <= 0) continue;
            stocked = true;
            int x = X[i], y = Y[i], half = ICON_SIZE[i] / 2 + (sector == i ? 1 : 0);
            int iy = y - 5;
            g.blit(ICONS, x - half, iy - half, x + half, iy + half, i * .25f, (i + 1) * .25f, 0, .5f);
            centered(g, f, "\u00d7" + amount, x, y + 13, 46, 1.07f, sector == i ? AMBER : WHITE);
        }
        if (sector >= 0) {
            Kind kind = kind(sector);
            centered(g, f, Component.translatable("item.apexduet." + kind.path).getString(), 0, -11, 82, 1.34f, WHITE);
            String seconds = kind.ticks % 20 == 0 ? Integer.toString(kind.ticks / 20) : Float.toString(kind.ticks / 20f);
            centered(g, f, Component.translatable("hero.apexduet.seconds", seconds).getString(), 0, 5, 78, .98f, AMBER);
        } else if (!stocked) {
            centered(g, f, Component.translatable("supply.apexduet.wheel_empty").getString(), 0, -4, 82, 1.14f, WHITE);
        } else {
            g.fill(-6, -1, 6, 1, 0xeef4efe3);
            g.fill(-1, -6, 1, 6, 0xeef4efe3);
        }
        pose.popMatrix();
    }

    private static void centered(GuiGraphicsExtractor g, Font f, String text, int x, int y, int width, float max, int color) {
        int textWidth = f.width(text);
        float scale = Math.min(max, width / (float)Math.max(1, textWidth));
        g.pose().pushMatrix();
        g.pose().translate(x - textWidth * scale * .5f, y);
        g.pose().scale(scale, scale);
        g.text(f, text, 0, 0, color, true);
        g.pose().popMatrix();
    }

    private SupplyWheelHud() {}
}
