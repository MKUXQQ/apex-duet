package dev.apexduet.client;

import dev.apexduet.Duet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;

final class HeirloomAudio {
    // The two drone inspections use the same pair of production sound stems.
    private static final String[] BAT_INSPECT = {
            "bat_look", "bat_can", "bat_flyer", "bat_refuel", "bat_cards", "bat_flyer"
    };
    // The two bottle motions and the three robot motions share events in the retail RSEQ.
    private static final String[] DUET_INSPECT = {
            "blade_retail_basic", "blade_retail_ben", "blade_retail_bottle", "blade_retail_bottle",
            "blade_retail_sushi_1", "blade_retail_sushi_2", "blade_retail_sushi_3",
            "blade_retail_sushi_robot", "blade_retail_sushi_robot", "blade_retail_sushi_robot"
    };
    private static LocalPlayer owner, movementPlayer;
    private static Item item, movementItem;
    private static SoundInstance current;
    private static int ends, nextStanceTick;
    private static Stance previous;

    private enum Stance {
        STAND, RUN, LOW;
        static Stance of(LocalPlayer p) {
            if (p.isCrouching() || p.isShiftKeyDown()) return LOW;
            return p.isSprinting() ? RUN : STAND;
        }
        String soundName() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    static void stop() {
        if (current != null) Minecraft.getInstance().getSoundManager().stop(current);
        current = null;
        owner = null;
        item = null;
    }

    private static void playSound(LocalPlayer p, Item held, String name, float volume, float seconds) {
        stop();
        Minecraft mc = Minecraft.getInstance();
        if (p == null || p != mc.player || !p.isAlive() || p.isSpectator() || !p.getMainHandItem().is(held)) return;
        owner = p;
        item = held;
        ends = p.tickCount + (int) Math.ceil(seconds * 20f) + 1;
        current = new SimpleSoundInstance(Duet.id("heirloom." + name), SoundSource.PLAYERS, volume, 1f,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        mc.getSoundManager().play(current);
    }

    static void play(LocalPlayer p, Motion.Clip clip, int variant) {
        if (clip == Motion.Clip.REST) { stop(); return; }
        if (clip == Motion.Clip.GRAND_SLAM_INSPECT) {
            playSound(p, Duet.GRAND_SLAM, BAT_INSPECT[variant], .83f, GrandSlamRetail.duration(GrandSlamRetail.INSPECT, variant));
            return;
        }
        String sound = switch (clip) {
            case DUET_RETAIL_INSPECT -> DUET_INSPECT[variant];
            case LOOK -> "blade_look";
            case TRIAL -> "blade_trial";
            case TOAST -> "blade_toast";
            case SUSHI_FRONT -> "blade_food";
            case INSPECT_SPIN -> "blade_low_spin";
            case SPRINT_SPIN -> "blade_run_spin";
            case PALM_SPIN -> "blade_palm_spin";
            case CROSS_PASS -> "blade_cross_pass";
            case HIGH_CATCH -> "blade_high_catch";
            case DRAW -> "blade_draw_" + variant;
            case STRIKE -> "blade_attack_" + variant;
            default -> null;
        };
        if (sound != null) playSound(p, Duet.BLADES, sound, .84f, Motion.duration(clip, variant));
    }

    static void batDraw(int style) {
        if (!DuetClient.isGrandSlamInspecting()) playSound(Minecraft.getInstance().player, Duet.GRAND_SLAM,
                "bat_draw_" + style, .81f, GrandSlamRetail.duration(GrandSlamRetail.DRAW, style));
    }

    static void batStrike(int style) {
        playSound(Minecraft.getInstance().player, Duet.GRAND_SLAM, "bat_attack_" + style,
                .86f, GrandSlamRetail.duration(GrandSlamRetail.HIT, style));
    }

    static void forgetMovement() {
        movementPlayer = null;
        movementItem = null;
    }

    static void tick(LocalPlayer p) {
        if (owner != null && (p != owner || !p.isAlive() || p.isSpectator() || !p.getMainHandItem().is(item)
                || p.isUsingItem() || SupplyReserveClient.active() || p.tickCount >= ends)) stop();
        // Track real stance edges during an action, so leaving an inspection does not replay an old edge.
        Item held = p.getMainHandItem().getItem();
        Stance stance = Stance.of(p);
        if (movementPlayer != p || movementItem != held) {
            movementPlayer = p;
            movementItem = held;
            previous = stance;
            nextStanceTick = p.tickCount;
            return;
        }
        Stance from = previous;
        previous = stance;
        if (current != null || from == stance || p.tickCount < nextStanceTick) return;
        String prefix = held == Duet.GRAND_SLAM ? "bat_" : "blade_";
        playSound(p, held, prefix + from.soundName() + "_" + stance.soundName(), .55f, .68f);
        nextStanceTick = p.tickCount + 4;
    }

    private HeirloomAudio() {}
}
