package dev.apexduet.client;

import dev.apexduet.hero.ApexAudio;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** One local, cancellable cue from the recorded action. Never loop the recording itself. */
final class GreatswordAudio {
    private static SoundInstance playing;
    private static String queued;
    private static int nextTick, repeatTicks, endTick;

    static void start(LocalPlayer p, GreatswordMotion.Clip clip, int tick) {
        if (clip.carry()) {
            // A completed draw or inspection may have a short natural tail.
            if (tick < endTick) stop();
            queued = null;
            return;
        }
        stop();
        int variant = clip.variant();
        queued = switch (clip.channel()) {
            case "FIRST_DRAW" -> "first_draw";
            case "DRAW" -> clip == GreatswordMotion.Clip.RUN_DRAW || variant == 0 ? "draw" : "draw_" + (variant + 2);
            case "INSPECT" -> variant == 0 ? "inspect" : "inspect_2";
            case "SPIN" -> "spin";
            case "ATTACK" -> switch (variant) {
                case 0 -> "slash";
                case 1 -> "return";
                default -> "attack_" + (variant + 1);
            };
            default -> null;
        };
        if (queued == null) return;
        nextTick = tick;
        endTick = tick + Math.round(clip.duration() * 20);
        repeatTicks = queued.equals("spin") ? endTick - tick : 0;
        tick(p);
    }

    static void tick(LocalPlayer p) {
        if (queued == null || p.tickCount < nextTick) return;
        var mc = Minecraft.getInstance();
        if (mc.player != p || !GreatswordHands.equipped(p)) { stop(); return; }
        var event = ApexAudio.get("greatsword." + queued);
        if (event == null) { stop(); return; }
        if (playing != null) mc.getSoundManager().stop(playing);
        playing = new SimpleSoundInstance(event.location(), SoundSource.PLAYERS, .85f, 1f,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        mc.getSoundManager().play(playing);
        if (repeatTicks > 0) nextTick += repeatTicks;
        else queued = null;
    }

    static void stop() {
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
        queued = null;
        endTick = 0;
    }

    private GreatswordAudio() {}
}
