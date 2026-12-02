package dev.apexduet.client;

import dev.apexduet.Duet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** Each local animation owns one cancellable foley track, independent of legend dialogue. */
final class ButterflyKnifeAudio {
    private static SoundInstance active;

    static void action(int clip) {
        stop();
        String cue = switch (clip) {
            case 1 -> "knife_draw";
            case 2 -> "knife_balansiong";
            case 3 -> "knife_showcase";
            case 4 -> "knife_sprint";
            case 5 -> "knife_swing";
            default -> null;
        };
        if (cue == null) return;
        active = new SimpleSoundInstance(Duet.id("octane_fx." + cue), SoundSource.PLAYERS, .95f, 1f,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        Minecraft.getInstance().getSoundManager().play(active);
    }

    static void stop() {
        if (active != null) {
            Minecraft.getInstance().getSoundManager().stop(active);
            active = null;
        }
    }
    private ButterflyKnifeAudio() {}
}
