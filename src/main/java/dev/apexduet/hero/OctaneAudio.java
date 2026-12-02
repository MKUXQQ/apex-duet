package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** All cues originate from accepted server actions. A null excluded player includes the owner. */
enum OctaneAudio {
    STIM("stim"), SURGE("surge"), STIM_END("stim_end"), SURGE_END("surge_end"),
    PAD_THROW("pad_throw"), PAD_LAND("pad_land"), PAD_LAUNCH("pad_launch"), PAD_DOUBLE("pad_double"),
    PAD_LAUNCH_UPGRADED("pad_launch_upgraded"), PAD_DOUBLE_UPGRADED("pad_double_upgraded"), PAD_THIRD("pad_third");

    private final String path;
    private Holder.Reference<SoundEvent> sound;

    OctaneAudio(String name) { path = "octane_fx." + name; }

    static void register() {
        for (var cue : values()) {
            var id = Duet.id(cue.path);
            cue.sound = Registry.registerForHolder(BuiltInRegistries.SOUND_EVENT, id,
                    SoundEvent.createVariableRangeEvent(id));
        }
    }

    void on(ServerPlayer player) {
        player.level().playSound(null, player, sound, SoundSource.PLAYERS, 1f, 1f);
    }

    void at(ServerLevel level, Vec3 position) {
        level.playSound(null, position.x, position.y, position.z, sound, SoundSource.PLAYERS, 1f, 1f);
    }
}
