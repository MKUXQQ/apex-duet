package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

public enum VantageAudio {
    SELECT("select", .92f),
    RIFLE_DRAW("rifle_draw", .74f),
    RIFLE_HOLSTER("rifle_holster", .62f),
    RIFLE_ADS("rifle_ads", .63f),
    RIFLE_FIRE("rifle_fire", 1f, 96),
    RIFLE_BOLT("rifle_bolt", .74f),
    SPOT("spot", .68f),
    ECHO_DEPLOY("echo_deploy", .84f, 28),
    ECHO_RECALL("echo_recall", .83f, 32),
    ECHO_LAUNCH("echo_launch", .92f, 40),
    ECHO_DOUBLE_JUMP("echo_double_jump", .89f, 36),
    ECHO_WHISTLE("echo_whistle", .93f, 52);

    private final String key;
    private final float volume;
    private final int range;
    private Holder.Reference<SoundEvent> event;

    VantageAudio(String key, float volume) { this(key, volume, 16); }
    VantageAudio(String key, float volume, int range) {
        this.key = key;
        this.volume = volume;
        this.range = range;
    }

    static void register() {
        for (var cue : values()) {
            var id = Duet.id("vantage." + cue.key);
            cue.event = Registry.registerForHolder(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createFixedRangeEvent(id, cue.range));
        }
    }

    public SoundEvent sound() { return event.value(); }

    public void self(ServerPlayer player) {
        player.connection.send(new ClientboundSoundPacket(event, SoundSource.PLAYERS,
                player.getX(), player.getEyeY(), player.getZ(), volume, 1, player.getRandom().nextLong()));
    }

    public void play(ServerPlayer player) { at(player.level(), player.getEyePosition()); }

    public void at(ServerLevel level, Vec3 position) {
        level.playSound(null, position.x, position.y, position.z, event, SoundSource.PLAYERS, volume, 1);
    }
}
