package dev.apexduet.client;

import dev.apexduet.hero.ApexAudio;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** Final upgrade recording. Only the three-turn spin repeats, until the hand catches it. */
final class PrismAudio {
    private static SoundInstance playing;
    private static String queued;
    private static int nextTick, repeatTicks;
    private static int catchTick;
    private static int turnTick;

    static void start(LocalPlayer p, PrismMotion clip, int tick) {
        stop();
        queued = switch (clip) {
            case DRAW -> "prism_kunai.draw";
            case INSPECT -> "prism_kunai.inspect";
            case SHOWCASE -> "prism_kunai.catch";
            case ROLL -> "prism_kunai.spin";
            case SPIN -> "prism_kunai.spin";
            case CATCH -> "prism_kunai.catch";
            case SWEEP, HEAVY -> "prism_kunai.sweep";
            case RETURN -> "prism_kunai.return";
            case IDLE, SHEATHE -> null;
        };
        // Leave the slow face changes quiet. The short roll has one spin, then a
        // separate catch at frame 18, well before the hands separate again.
        nextTick = tick + switch (clip) {
            case SHOWCASE -> 52;
            case ROLL -> 7;
            default -> 0;
        };
        if (clip == PrismMotion.ROLL) catchTick = tick + 12;
        if (clip == PrismMotion.HEAVY) {
            turnTick = tick + 12;
            catchTick = tick + 21;
        }
        repeatTicks = clip == PrismMotion.SPIN ? Math.round(3 * clip.duration() * 20) : 0;
        tick(p);
    }

    static void tick(LocalPlayer p) {
        if (queued == null || p.tickCount < nextTick) return;
        var mc = Minecraft.getInstance();
        if (mc.player != p || !PrismHands.equipped(p)) { stop(); return; }
        var event = ApexAudio.get(queued);
        if (event == null) { stop(); return; }
        if (playing != null) mc.getSoundManager().stop(playing);
        float pitch = turnTick != 0 ? .88f : 1f;
        playing = new SimpleSoundInstance(event.location(), SoundSource.PLAYERS, .85f, pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        mc.getSoundManager().play(playing);
        if (turnTick != 0) {
            queued = "prism_kunai.spin";
            nextTick = turnTick;
            turnTick = 0;
        } else if (catchTick != 0) {
            queued = "prism_kunai.catch";
            nextTick = catchTick;
            catchTick = 0;
        } else if (repeatTicks > 0) nextTick += repeatTicks;
        else queued = null;
    }

    static void stop() {
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
        queued = null;
        turnTick = catchTick = 0;
    }

    private PrismAudio() {}
}
