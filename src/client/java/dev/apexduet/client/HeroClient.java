package dev.apexduet.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.OctaneAbilities;
import dev.apexduet.hero.ApexAudio;
import dev.apexduet.hero.VantageAudio;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import java.util.HashSet;
import java.util.Set;


public final class HeroClient {
    static final KeyMapping.Category APEX = KeyMapping.Category.register(Duet.id("apex"));
    static KeyMapping tactical, ultimate, upgrade, supplies;
    private static SoundInstance selectionSound;
    private static ClientLevel level;
    private static LocalPlayer player;
    private static boolean wasActive, aiming, suppressUse, upgradeHeld, suppliesHeld;
    private static int drillStart = -32, ballStart = -32;
    private static int stimStart = -32, padStart = -32;
    private static boolean jumpHeld, pathfinderUseHeld, pathfinderZiplineRiding;
    private static final Set<Integer> pathfinderZiplineRiders = new HashSet<>();
    private static final PadFlightCounter flight=new PadFlightCounter();
    static int airJumps(int tick){return flight.remaining(tick);}
    static boolean pathfinderZiplineRiding() { return pathfinderZiplineRiding; }
    static boolean pathfinderZiplineRiding(Player rider) {
        return rider != null && pathfinderZiplineRiders.contains(rider.getId());
    }
    static final int STIM_ANIMATION_TICKS = 14;

    static void init() {
        LegendVoiceClient.init();
        HeroDemoActionClient.init();
        KunaiRemoteActions.init();
        HeirloomPoseClient.init();
        ApexHudCommands.init();
        // A new id prevents the previous default G in options.txt from overriding Z.
        tactical = key("tactical_drill", InputConstants.KEY_Z);
        ultimate = key("ultimate_ball", InputConstants.KEY_V);
        upgrade = key("upgrade", InputConstants.KEY_U);
        supplies = key("supply_wheel", InputConstants.KEY_X);
        VantageClient.init(key("vantage_sight", InputConstants.KEY_B),key("vantage_zoom", InputConstants.KEY_R));
        SupplyReserveClient.init();
        MaggieStunHud.init();
        OctaneStimHud.init();
        ClientPlayNetworking.registerGlobalReceiver(HeroNetwork.Signal.TYPE, (packet, ctx) -> {
            Minecraft mc = ctx.client();
            if (mc.player == null || mc.level == null || ctx.player() != mc.player) return;
            context(mc);
            switch (packet.code()) {
                case HeroNetwork.OPEN -> {
                    if (mc.gui.screen() == null && mc.gui.overlay() == null) open(mc);
                }
                case HeroNetwork.MARK -> MaggieClientMarks.mark(packet.arg());
                case HeroNetwork.DUET_KILL -> DuetClient.duetKill(mc.player);
                case HeroNetwork.DUET_INSPECT -> DuetClient.duetInspect(mc,packet.arg());
                case HeroNetwork.SELECTED -> {
                    LegendVoiceClient.heroSelected(mc, packet.arg());
                    HudChoices.close();
                    VantageClient.resetInput();
                    MaggieClientMarks.clear();
                    aiming = suppressUse = false;
                    drillStart = ballStart = stimStart = padStart = -32;
                    if (selectionSound != null) mc.getSoundManager().stop(selectionSound);
                    selectionSound = switch(packet.arg()) {
                        case HeroState.MAGGIE -> SimpleSoundInstance.forUI(ApexAudio.get("maggie.select"), 1f, .85f);
                        case HeroState.VANTAGE -> SimpleSoundInstance.forUI(VantageAudio.SELECT.sound(), 1f, .92f);
                        default -> null;
                    };
                    if (selectionSound!=null) mc.getSoundManager().play(selectionSound);
                }
                case HeroNetwork.UPGRADE_READY -> mc.player.sendOverlayMessage(
                        Component.translatable("hero.apexduet.upgrade_ready"));
                case HeroNetwork.CAST_DRILL, HeroNetwork.CAST_BALL -> {
                    DuetClient.stopInspect();
                    aiming = false;
                    drillStart = packet.code() == HeroNetwork.CAST_DRILL ? mc.player.tickCount : -32;
                    ballStart = packet.code() == HeroNetwork.CAST_BALL ? mc.player.tickCount : -32;
                }
                case HeroNetwork.CAST_STIM, HeroNetwork.CAST_PAD -> {
                    DuetClient.stopInspect();
                    aiming = false;
                    if (packet.code() == HeroNetwork.CAST_STIM) { OctanePov.interruptInspect(); stimStart = mc.player.tickCount; }
                    else padStart = mc.player.tickCount;
                }
                case HeroNetwork.CAST_PATHFINDER_GRAPPLE -> {
                    DuetClient.stopInspect();
                    aiming=false;
                    LegendVoiceClient.playAbility(mc, HeroState.PATHFINDER, false);
                }
                case HeroNetwork.CAST_PATHFINDER_ZIPLINE -> {
                    DuetClient.stopInspect();
                    aiming=false;
                }
                case HeroNetwork.PATHFINDER_ZIPLINE_RIDE_START -> {
                    PathfinderAudioClient.startZiplineLoop(packet.arg());
                    pathfinderZiplineRiders.add(packet.arg());
                    if (packet.arg() == mc.player.getId()) pathfinderZiplineRiding = true;
                }
                case HeroNetwork.PATHFINDER_ZIPLINE_RIDE_STOP -> {
                    PathfinderAudioClient.stopZiplineLoop(packet.arg());
                    pathfinderZiplineRiders.remove(packet.arg());
                    if (packet.arg() == mc.player.getId()) pathfinderZiplineRiding = false;
                }
                case HeroNetwork.PAD_FLIGHT -> {flight.start(packet.arg(),mc.player.tickCount);jumpHeld=mc.options.keyJump.isDown();}
                case HeroNetwork.PAD_FLIGHT_REMAINING -> flight.update(packet.arg());
                case HeroNetwork.CAST_TACTICAL -> LegendVoiceClient.playAbility(mc, packet.arg(), false);
                case HeroNetwork.CAST_SUPER -> LegendVoiceClient.playAbility(mc, packet.arg(), true);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            HeroAnimationAssets.tickGaits(mc);
            context(mc);
            if(!usable(mc))flight.clear();
            boolean active = usable(mc) && Heroes.state(mc.player).active();
            if (wasActive && !active) reset();
            wasActive = active;
            HudChoices.tick(mc);
            VantageClient.tick(mc, active && Heroes.state(mc.player).vantage() && inGame(mc));
            if (!active || !inGame(mc) || HudChoices.active() || SupplyReserveClient.active()) aiming = false;
            if (aiming) MaggieHud.updateAim(mc);
            if (!mc.options.keyUse.isDown()) suppressUse = false;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            if (selectionSound != null) mc.getSoundManager().stop(selectionSound);
            selectionSound = null;
            PathfinderAudioClient.stopAll();
            level = null;
            player = null;
            flight.clear();jumpHeld=false;pathfinderZiplineRiding=false;pathfinderZiplineRiders.clear();
            pathfinderUseHeld=mc.options.keyUse.isDown();
            reset();
            VantageOverlay.clear();
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, Duet.id("maggie_abilities"), MaggieHud::draw);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Duet.id("pad_air_jumps"), PadFlightHud::draw);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Duet.id("choices"), HudChoices::draw);
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, original -> (g, dt) -> {
            if (!HudChoices.suppliesOpen() && !VantageClient.scoped()) original.extractRenderState(g, dt);
        });
        for (var bar : new net.minecraft.resources.Identifier[]{VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR,
                VanillaHudElements.ARMOR_BAR, VanillaHudElements.AIR_BAR, VanillaHudElements.MOUNT_HEALTH,
                VanillaHudElements.INFO_BAR, VanillaHudElements.INFO_BAR_FOREGROUND, VanillaHudElements.EXPERIENCE_LEVEL})
            HudElementRegistry.replaceElement(bar, original -> (g, dt) -> {
                var mc = Minecraft.getInstance();
                if (!usable(mc) || !Heroes.state(mc.player).active()) original.extractRenderState(g, dt);
            });
    }

    private static KeyMapping key(String name, int code) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.apexduet." + name, code, APEX));
    }

    private static void context(Minecraft mc) {
        if (level != mc.level || player != mc.player) {
            flight.clear();jumpHeld=false;pathfinderZiplineRiding=false;pathfinderZiplineRiders.clear();pathfinderUseHeld=false;
            reset();
            VantageOverlay.changeLevel(mc.level);
            level = mc.level;
            player = mc.player;
        }
    }

    private static void reset() {
        wasActive = aiming = suppressUse = upgradeHeld = suppliesHeld = false;
        drillStart = ballStart = stimStart = padStart = -32;
        HudChoices.reset();
        MaggieClientMarks.clear();
        VantageClient.resetInput();
    }

    private static boolean usable(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.player.isAlive() && !mc.player.isSpectator();
    }

    private static boolean inGame(Minecraft mc) {
        return mc.isWindowActive() && mc.gui.screen() == null && mc.gui.overlay() == null;
    }

    private static boolean press(KeyMapping key) {
        boolean pressed = key.consumeClick();
        while (key.consumeClick()) {}
        return pressed;
    }

    static void input(Minecraft mc) {
        context(mc);
        boolean use = mc.options.keyUse.isDown();
        boolean usePressed = use && !pathfinderUseHeld;
        pathfinderUseHeld = use;
        boolean jump=mc.options.keyJump.isDown();
        if (jump && !jumpHeld && usable(mc) && inGame(mc)) {
            if (pathfinderZiplineRiding || Heroes.state(mc.player).pathfinder()) send(HeroNetwork.PATHFINDER_SUPER_GRAPPLE);
            else if (flight.remaining(mc.player.tickCount)>0 && !mc.player.onGround()) send(HeroNetwork.PAD_AIR_JUMP);
        }
        jumpHeld=jump;
        boolean drill = press(tactical), ball = press(ultimate);
        boolean perks = press(upgrade) && !upgradeHeld, meds = press(supplies) && !suppliesHeld;
        upgradeHeld = upgrade.isDown();
        suppliesHeld = supplies.isDown();
        if (!usable(mc) || !inGame(mc)) { aiming = false; HudChoices.close(); return; }
        var state = Heroes.state(mc.player);
        if (usePressed && !HudChoices.active() && !SupplyReserveClient.active() && nearZipline(mc)) {
            send(HeroNetwork.PATHFINDER_ZIPLINE_GRAB);
            suppressUse = true;
        }
        if (meds) {
            aiming = false;
            if (SupplyReserveClient.active()) {
                HudChoices.close();
                SupplyReserveClient.cancel();
            } else HudChoices.toggleSupplies(mc);
            return;
        }
        if (!state.active()) { aiming = false; return; }
        if (perks) {
            aiming = false;
            HudChoices.togglePerks(mc, state.pendingTier());
            if (state.pendingTier() == 0)
                mc.player.sendOverlayMessage(state.tier()==3?Component.translatable("hero.apexduet.perks_done"):
                        Component.translatable("hero.apexduet.evo_next",state.remaining()));
            return;
        }
        if (HudChoices.active()) { aiming = false; return; }
        if (SupplyReserveClient.active()) {
            aiming = false;
            if (!drill && !ball) return;
            SupplyReserveClient.cancel();
        }
        if (state.vantage()) {
            aiming=false;
            VantageClient.input(mc,drill,ball,suppressUse);
            return;
        }
        long now = mc.level.getGameTime();
        if (state.octane()) {
            aiming = false;
            var octane = OctaneAbilities.state(mc.player);
            if (drill && octane.canStim(now))
                send(HeroNetwork.STIM);
            if (ball && octane.charges(now)>0) send(HeroNetwork.JUMP_PAD);
            return;
        }
        if (state.pathfinder()) {
            aiming=false;
            if (drill) send(HeroNetwork.PATHFINDER_GRAPPLE);
            if (ball) send(HeroNetwork.PATHFINDER_ZIPLINE);
            return;
        }
        if (drill && state.drillCount(now) > 0) aiming = true;
        if (aiming) {
            boolean usePress = press(mc.options.keyUse);
            if (usePress || mc.options.keyUse.isDown()) {
                aiming = false;
                suppressUse = true;
                return;
            }
        }
        if (ball && state.ballAt() <= now) {
            aiming = false;
            send(HeroNetwork.BALL);
        } else if (aiming && !tactical.isDown()) {
            aiming = false;
            // Key release can precede the movement packet for this frame's mouse turn.
            if (ClientPlayNetworking.canSend(HeroNetwork.DrillAim.TYPE))
                ClientPlayNetworking.send(new HeroNetwork.DrillAim(mc.player.getXRot(), mc.player.getYRot()));
            else send(HeroNetwork.DRILL);
        }
    }

    private static void open(Minecraft mc) {
        HudChoices.close();
        if (SupplyReserveClient.active()) SupplyReserveClient.cancel();
        aiming = false;
        suppressUse = true;
        if (ClientPlayNetworking.canSend(HeroNetwork.Action.TYPE)) mc.gui.setScreen(new LegendRosterScreen());
        else mc.player.sendSystemMessage(Component.translatable("hero.apexduet.requires_server"));
    }

    public static void send(int action) {
        if (Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(HeroNetwork.Action.TYPE))
            ClientPlayNetworking.send(new HeroNetwork.Action(action));
    }

    public static boolean blockUse() {
        Minecraft mc = Minecraft.getInstance();
        if (usable(mc) && mc.options.keyUse.isDown() && nearZipline(mc)) return true;
        if (HudChoices.active()) return true;
        if (aiming) {
            aiming = false;
            suppressUse = true;
        }
        return suppressUse || VantageClient.blockUse();
    }

    private static boolean nearZipline(Minecraft mc) {
        return PathfinderCableClient.canGrabZipline(mc.player);
    }

    public static float castAge(boolean ball, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || player != mc.player || level != mc.level) return -1;
        int start = ball ? ballStart : drillStart;
        int age = player.tickCount - start;
        return start >= 0 && age >= 0 && age < (ball ? 13 : 9) ? age + partial : -1;
    }


    static float octaneCastAge(boolean pad, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || player != mc.player || level != mc.level) return -1;
        int start = pad ? padStart : stimStart;
        int age = player.tickCount - start;
        return start >= 0 && age >= 0 && age < (pad ? 12 : STIM_ANIMATION_TICKS) ? age + partial : -1;
    }

    static boolean aiming() { return aiming; }
    static boolean busy() {
        return aiming || HudChoices.active() || SupplyReserveClient.active() || VantageClient.rifle() || VantageClient.scoped()
                || castAge(false, 0) >= 0 || castAge(true, 0) >= 0
                || octaneCastAge(false, 0) >= 0 || octaneCastAge(true, 0) >= 0;
    }
    private HeroClient() {}
}
