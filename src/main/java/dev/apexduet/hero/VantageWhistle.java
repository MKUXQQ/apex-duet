package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public final class VantageWhistle {
    public static final int DURATION = 22;
    private static final long WORN = -1L;
    private static final AttachmentType<Long> START = AttachmentRegistry.create(Duet.id("vantage_arrival_whistle"),
            builder -> builder.syncWith(ByteBufCodecs.VAR_LONG, AttachmentSyncPredicate.all()));

    static void init() {}

    static void equip(ServerPlayer owner) {
        ((AttachmentTarget)owner).setAttached(START, WORN);
    }

    public static boolean worn(Player player) {
        return player != null && player.isAlive() && !player.isSpectator() && ((AttachmentTarget)player).hasAttached(START);
    }

    static void arrive(ServerPlayer owner) {
        ((AttachmentTarget)owner).setAttached(START, owner.level().getGameTime());
    }

    public static float age(Player player, float partial) {
        if (player == null || !player.isAlive() || player.isSpectator()) return -1;
        Long start = ((AttachmentTarget)player).getAttached(START);
        if (start == null || start == WORN) return -1;
        float elapsed = Math.max(0, (player.level().getGameTime() - start) + partial);
        return elapsed < DURATION ? elapsed : -1;
    }

    static void tick(ServerPlayer owner, long now) {
        Long start = ((AttachmentTarget)owner).getAttached(START);
        if (start == null || start == WORN) return;
        long age = now - start;
        if (age == 3) VantageAudio.ECHO_WHISTLE.play(owner);
        else if (age >= DURATION) equip(owner);
    }

    static void clear(ServerPlayer owner) {
        var target = (AttachmentTarget)owner;
        if (target.hasAttached(START)) target.removeAttached(START);
    }

    private VantageWhistle() {}
}
