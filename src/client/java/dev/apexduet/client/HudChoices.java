package dev.apexduet.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.SupplyItem.Kind;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class HudChoices {
    private enum Mode { CLOSED, PERKS, SUPPLIES }
    private static final int[] PERKS = {
            HeroNetwork.GUNRUNNING, HeroNetwork.FIRE_BALL, HeroNetwork.BIG_DRILL, HeroNetwork.DRILLSLINGER
    };
    private static Mode mode = Mode.CLOSED;
    private static int tier, side, sector = -1, swallowedButtons;
    private static boolean swallowedEscape;
    private static double x, y;

    static boolean active() { return mode != Mode.CLOSED; }
    static boolean suppliesOpen() { return mode == Mode.SUPPLIES; }

    private static boolean available(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.isSleeping() && !mc.gui.hud.isHidden() && mc.isWindowActive()
                && mc.gui.screen() == null && mc.gui.overlay() == null && mc.mouseHandler.isMouseGrabbed();
    }

    static void tick(Minecraft mc) {
        if (!active()) return;
        if (!available(mc) || mode == Mode.PERKS && Heroes.state(mc.player).pendingTier() != tier) close();
    }

    static void togglePerks(Minecraft mc, int pending) {
        boolean closing = mode == Mode.PERKS;
        close();
        if (!closing && (pending == 2 || pending == 3) && available(mc)) {
            enter(mc, Mode.PERKS);
            tier = pending;
        }
    }

    static void toggleSupplies(Minecraft mc) {
        boolean closing = mode == Mode.SUPPLIES;
        close();
        if (!closing && available(mc)) enter(mc, Mode.SUPPLIES);
    }

    private static void enter(Minecraft mc, Mode next) {
        mode = next;
        // Only attack/use are exclusive to these overlays. Leave every movement binding alone.
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        while (mc.options.keyAttack.consumeClick()) {}
        while (mc.options.keyUse.consumeClick()) {}
    }

    static void close() {
        mode = Mode.CLOSED;
        tier = side = 0;
        sector = -1;
        x = y = 0;
    }

    static void reset() {
        close();
        swallowedButtons = 0;
        swallowedEscape = false;
    }

    public static boolean move(Minecraft mc, long window, double dx, double dy) {
        if (!active() || window != mc.getWindow().handle()) return false;
        tick(mc);
        if (!active()) return false;
        double radius = Math.clamp(mc.getWindow().getScreenHeight() * .065, 22, 110);
        if (mode == Mode.PERKS) {
            x = Math.clamp(x + dx / radius, -1, 1);
            side = Math.abs(x) < .19 ? 0 : x < 0 ? -1 : 1;
        } else {
            x += dx / radius;
            y += dy / radius;
            double length = Math.hypot(x, y);
            if (length > 1) { x /= length; y /= length; }
            sector = length < .22 ? -1 : Math.abs(x) > Math.abs(y) ? (x > 0 ? 1 : 3) : (y > 0 ? 2 : 0);
        }
        return true;
    }

    public static boolean button(Minecraft mc, long window, int button, int action) {
        if (window != mc.getWindow().handle()
                || button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) return false;
        int bit = 1 << button;
        if (action == InputConstants.RELEASE) {
            boolean captured = (swallowedButtons & bit) != 0;
            swallowedButtons &= ~bit;
            return captured;
        }
        if (action != InputConstants.PRESS) return false;
        swallowedButtons &= ~bit;
        tick(mc);
        if (!active()) {
            if (available(mc) && SupplyReserveClient.active()) {
                SupplyReserveClient.cancel();
                swallowedButtons |= bit;
                return true;
            }
            return false;
        }
        swallowedButtons |= bit;
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            close();
        } else if (mode == Mode.PERKS && side != 0) {
            int actionId = PERKS[(tier == 2 ? 0 : 2) + (side > 0 ? 1 : 0)];
            close();
            HeroClient.send(actionId);
        } else if (mode == Mode.SUPPLIES && SupplyWheelHud.available(sector)) {
            Kind kind = SupplyWheelHud.kind(sector);
            close();
            SupplyReserveClient.select(kind);
        }
        return true;
    }

    public static boolean escape(Minecraft mc, long window, int action) {
        if (window != mc.getWindow().handle()) return false;
        if (action == InputConstants.RELEASE) {
            boolean captured = swallowedEscape;
            swallowedEscape = false;
            return captured;
        }
        if (action != InputConstants.PRESS) return swallowedEscape;
        tick(mc);
        swallowedEscape = active();
        if (swallowedEscape) close();
        return swallowedEscape;
    }

    static void draw(GuiGraphicsExtractor g, DeltaTracker ignored) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || !available(mc)) return;
        if (mode == Mode.SUPPLIES) SupplyWheelHud.draw(g, mc, sector);
        else PerkBannerHud.draw(g, mc, tier, side);
    }

    private HudChoices() {}
}
