package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.MaggieField;
import dev.apexduet.hero.OctaneAbilities;
import dev.apexduet.hero.VantageAbilities;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class MaggieHud {
    private static final Identifier DRILL = Duet.id("textures/gui/riot_drill.png");
    private static final Identifier BALL = Duet.id("textures/gui/wrecking_ball.png");
    private static final Identifier PATHFINDER_GRAPPLE = Duet.id("textures/gui/pathfinder_grapple.png");
    private static final Identifier PATHFINDER_ZIPLINE = Duet.id("textures/gui/pathfinder_zipline.png");
    private static final Identifier STIM = Duet.id("textures/gui/octane_stim.png"), PAD = Duet.id("textures/gui/octane_pad.png");
    private static final Identifier ECHO = Duet.id("textures/gui/vantage_tactical.png"), RIFLE=Duet.id("textures/gui/vantage_ultimate.png");
    private static final Identifier TACTICAL_PLATE = Duet.id("textures/gui/tactical_plate.png");
    private static final Identifier ULTIMATE_PLATE = Duet.id("textures/gui/ultimate_plate.png");
    private static final int TEXT = 0xfff5f6f4, AMBER = 0xffffb653, ICE = 0xff78e1eb;
    private static double depth = Double.NaN;

    static void updateAim(Minecraft mc) {
        depth = MaggieField.previewDepth(mc.player);
    }

    static void draw(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null
                || !mc.player.isAlive() || mc.player.isSpectator()) return;
        var state = Heroes.state(mc.player);
        if (!state.active()) return;
        long now = mc.level.getGameTime();
        int count = state.drillCount(now), max = state.purple() == 2 ? 2 : 1;
        long drillLeft = count == max ? 0 : count == 0 ? state.nextDrill() - now : Math.max(state.drillAt(), state.spareAt()) - now;
        long ballLeft = state.pathfinder()?Math.max(0L,state.pathfinderZiplineNextAt(now)-now):Math.max(0L,state.ballAt()-now);
        Identifier tacticalIcon=state.octane()?STIM:state.vantage()?ECHO:state.pathfinder()?PATHFINDER_GRAPPLE:DRILL;
        Identifier ultimateIcon=state.octane()?PAD:state.vantage()?RIFLE:state.pathfinder()?PATHFINDER_ZIPLINE:BALL;
        int tacticalCooldown=state.octane()?OctaneAbilities.STIM_COOLDOWN:state.vantage()?VantageAbilities.TAC_TICKS:
                state.pathfinder()?HeroState.PATHFINDER_TACTICAL:HeroState.TACTICAL;
        var vantage=state.vantage()?VantageAbilities.state(mc.player):null;
        if (state.pathfinder()) {
            count=state.pathfinderGrappleCount(now); max=2;
            drillLeft=Math.max(0,state.pathfinderGrappleNextAt(now)-now);
        }
        if (vantage!=null) {
            drillLeft=Math.max(0,vantage.tacticalAt()-now); max=1; count=drillLeft==0?1:0;
            ballLeft=Math.max(0,vantage.nextRound()-now);
        }
        if (state.octane()) {
            var octane=OctaneAbilities.state(mc.player);
            drillLeft=Math.max(0,octane.nextStim(now)-now); max=1; count=drillLeft==0?1:0;
            ballLeft=octane.charges(now)>0?0:Math.max(0,Math.min(octane.padReady(),octane.reserve())-now);
        }
        int w = g.guiWidth(), h = g.guiHeight();
        var layout = ApexHudLayout.current().placement(mc, w, h);
        float scale = layout.unit();

        g.pose().pushMatrix();
        g.pose().translate(layout.left(), layout.bottom() - EvoHud.HEIGHT * scale);
        g.pose().scale(scale, scale);
        EvoHud.draw(g, mc, state);
        g.pose().translate(EvoHud.WIDTH + 5, EvoHud.HEIGHT - 46);
        tactical(g, mc.font, count, max, drillLeft, tacticalIcon,tacticalCooldown);
        g.pose().popMatrix();

        g.pose().pushMatrix();
        g.pose().translate(layout.ultimateX(), layout.ultimateBottom() - 63 * scale);
        g.pose().scale(scale, scale);
        int ultimateCharges=state.pathfinder()?state.pathfinderZiplineCount(now)
                :state.octane()?OctaneAbilities.state(mc.player).charges(now):vantage==null?-1:vantage.ammo(now);
        int ultimateMax=state.pathfinder()?(state.pathfinderPurple()==2?2:1):state.octane()?2:VantageAbilities.MAX_AMMO;
        ultimate(g, mc.font, ballLeft,ultimateCharges,state.octane(),ultimateIcon,state.pathfinder(),ultimateMax);
        g.pose().popMatrix();
        if (!HeroClient.aiming()) return;
        int cx = w / 2, cy = h / 2;
        int tint = Double.isNaN(depth) ? 0xffd2d8d8 : depth < 0 ? 0xffff7660 : AMBER;
        String aim = Double.isNaN(depth) ? label("aim_clear")
                : depth < 0 ? label("aim_thick") : label("aim_depth", String.format(Locale.ROOT, "%.1f", depth));
        String cancel = label("cast_cancel", mc.options.keyUse.getTranslatedKeyMessage());
        g.fill(cx - 9, cy - 2, cx - 8, cy + 3, tint);
        g.fill(cx + 8, cy - 2, cx + 9, cy + 3, tint);
        g.centeredText(mc.font, aim, cx, cy + 13, tint);
        g.centeredText(mc.font, cancel, cx, cy + 24, TEXT);
    }

    private static float remainingFraction(long ticks, int duration) {
        return 1 - Math.clamp((float)ticks / duration, 0f, 1f);
    }

    private static void tactical(GuiGraphicsExtractor g, Font f, int count, int max, long left, Identifier icon, int cooldown) {
        g.blit(TACTICAL_PLATE, 0, 0, 49, 46, 0, 1, 0, 1);
        if (icon==PATHFINDER_GRAPPLE) PathfinderGameIcons.draw(g,"grapple",10,3,27);
        else if (icon!=null) g.blit(icon, 10, 3, 37, 30, 0, 1, 0, 1);
        if (max == 2) {
            String charges = label("charges", count, max);
            g.fill(26, 1, 45, 11, 0xec27282c);
            EvoHud.fitted(g, f, charges, 35, 2, 17, .85f, count > 0 ? AMBER : TEXT, true);
        }
        if (left > 0) {
            String seconds = label("seconds", (left + 19) / 20);
            g.fill(5, 18, 44, 29, count == 0 ? 0xed292b2e : 0xdd292b2e);
            EvoHud.fitted(g, f, seconds, 24, 19, 34, 1f, TEXT, true);
        }
        String key = HeroClient.tactical.getTranslatedKeyMessage().getString();
        EvoHud.fitted(g, f, key, 24, 31, 36, 1.03f, count > 0 ? TEXT : 0xffc2c1bd, true);
        chargeLine(g, 7, 41, 35, remainingFraction(left, cooldown), AMBER);
    }

    private static void ultimate(GuiGraphicsExtractor g, Font f, long left, int rounds, boolean octane,Identifier icon,boolean pathfinder,int maxCharges) {
        g.blit(ULTIMATE_PLATE, 0, 0, 64, 63, 0, 1, 0, 1);
        Identifier shownIcon=octane?PAD:pathfinder?icon:rounds>=0?RIFLE:icon;
        if (pathfinder) PathfinderGameIcons.draw(g,"zipline",15,7,34);
        else if (shownIcon!=null) g.blit(shownIcon, 15, 7, 49, 41, 0, 1, 0, 1);
        float fill = remainingFraction(left, octane?OctaneAbilities.PAD_COOLDOWN:pathfinder?HeroState.ULTIMATE:rounds>=0?VantageAbilities.ROUND_TICKS:HeroState.ULTIMATE);
        if (rounds>=0) {
            g.fill(14,30,50,43,0xe929292b);
            EvoHud.fitted(g,f,rounds+" / "+maxCharges,32,32,34,1f,rounds==0?AMBER:TEXT,true);
        } else if (left > 0) {
            g.fill(13, 28, 51, 40, 0xe929292b);
            EvoHud.fitted(g, f, (int)(100 * fill) + "%", 32, 30, 34, 1f, TEXT, true);
        }
        chargeLine(g, 23, 44, 18, fill, ICE);
        String key = HeroClient.ultimate.getTranslatedKeyMessage().getString();
        int half = Math.clamp((f.width(key) + 9) / 2, 7, 27);
        g.fill(32 - half, 51, 32 + half, 63, 0xd31b1c1e);
        g.fill(32 - half, 62, 32 + half, 63, 0xffc5b89d);
        EvoHud.fitted(g, f, key, 32, 52, 2 * half - 4, 1.05f, TEXT, true);
    }

    private static void chargeLine(GuiGraphicsExtractor g, int x, int y, int width, float fill, int color) {
        g.fill(x, y, x + width, y + 1, 0xff65686b);
        int filled = Math.round(width * fill);
        if (filled > 0) g.fill(x, y, x + filled, y + 1, color);
    }

    private static String label(String key, Object... args) {
        return Component.translatable("hero.apexduet." + key, args).getString();
    }

    private MaggieHud() {}
}
