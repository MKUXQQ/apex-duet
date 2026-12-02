package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

public final class VantageMarks {
    static final int LIFE = 10 * 20;
    private static final int HEALTH_LIFE = 8 * 20;
    private static final Map<UUID, Map<UUID, Sight>> SIGHTS = new HashMap<>();
    private static final Map<UUID, Packet> SENT = new HashMap<>();
    private record Sight(ServerPlayer caster, PlayerTeam team, LivingEntity target, PlayerTeam targetTeam,
                         long until, boolean improved, Vec3 anchor) {
        boolean current(long now) {
            return until > now && caster.isAlive() && !caster.isRemoved() && !caster.isSpectator()
                    && Heroes.state(caster).vantage() && Objects.equals(team, caster.getTeam())
                    && Objects.equals(targetTeam, target.getTeam()) && eligible(caster, target);
        }
        Sight sample() {
            Vec3 next = head(target);
            return next.distanceToSqr(anchor) < .0001 ? this : new Sight(caster, team, target, targetTeam, until, improved, next);
        }
    }
    public record Entry(int entityId, UUID uuid, long expiresAt, float healthRatio,
                        float health, float maxHealth, Vec3 anchor) {
        static final StreamCodec<ByteBuf, Entry> STREAM = StreamCodec.composite(ByteBufCodecs.VAR_INT, Entry::entityId,
                UUIDUtil.STREAM_CODEC, Entry::uuid, ByteBufCodecs.VAR_LONG, Entry::expiresAt,
                ByteBufCodecs.FLOAT, Entry::healthRatio, ByteBufCodecs.FLOAT, Entry::health,
                ByteBufCodecs.FLOAT, Entry::maxHealth, Vec3.STREAM_CODEC, Entry::anchor, Entry::new);
    }
    private static Vec3 head(LivingEntity target) { return target.position().add(0, target.getBbHeight() + .22, 0); }
    public record Packet(Identifier dimension, List<Entry> marks) implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(Duet.id("vantage_marks"));
        private static final StreamCodec<ByteBuf, List<Entry>> ENTRIES = Entry.STREAM.apply(ByteBufCodecs.list(512));
        static final StreamCodec<ByteBuf, Packet> STREAM = StreamCodec.composite(Identifier.STREAM_CODEC,
                Packet::dimension, ENTRIES, Packet::marks, Packet::new);
        @Override public Type<Packet> type() { return TYPE; }
    }

    static void init() { PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE, Packet.STREAM); }
    static boolean eligible(ServerPlayer owner, LivingEntity target) {
        return owner != target && !target.isRemoved() && target.isAlive() && !target.isSpectator()
                && owner.level() == target.level() && !owner.isAlliedTo(target);
    }
    static boolean add(ServerPlayer owner, LivingEntity target, long now) {
        if (!eligible(owner, target)) return false;
        for (var row : SIGHTS.values()) {
            var old = row.get(target.getUUID());
            if (old != null && old.target == target && old.current(now) && teammate(old.caster, owner)) return false;
        }
        var mine = SIGHTS.computeIfAbsent(owner.getUUID(), ignored -> new HashMap<>());
        boolean improved = Heroes.state(owner).blue() == 2;
        mine.put(target.getUUID(), new Sight(owner, owner.getTeam(), target, target.getTeam(),
                now + (improved ? HEALTH_LIFE : LIFE), improved, head(target)));
        return true;
    }
    static boolean teammate(ServerPlayer owner, ServerPlayer viewer) {
        return viewer == owner || owner.getTeam() != null && owner.getTeam() == viewer.getTeam();
    }
    static void removeOwner(ServerPlayer player) { SIGHTS.remove(player.getUUID()); }
    static void disconnect(ServerPlayer player) { removeOwner(player); SENT.remove(player.getUUID()); }
    static void stop() { SIGHTS.clear(); SENT.clear(); }

    static void tick(MinecraftServer server) {
        if (SIGHTS.isEmpty() && SENT.isEmpty()) return;
        var players = server.getPlayerList();
        SIGHTS.entrySet().removeIf(row -> {
            var owner = players.getPlayer(row.getKey());
            if (owner == null || !owner.isAlive() || owner.isSpectator() || !Heroes.state(owner).vantage()) return true;
            long now = owner.level().getGameTime();
            row.getValue().values().removeIf(s -> s.caster != owner || !s.current(now));
            if (now % 4 == 0) row.getValue().replaceAll((id, sight) -> sight.sample());
            return row.getValue().isEmpty();
        });
        Map<ServerPlayer, Map<UUID, Entry>> byViewer = new HashMap<>();
        for (var row : SIGHTS.entrySet()) {
            var owner = players.getPlayer(row.getKey());
            if (owner == null) continue;
            for (var viewer : owner.level().players()) {
                if (!viewer.isAlive() || viewer.isSpectator() || !teammate(owner, viewer)) continue;
                var entries = byViewer.computeIfAbsent(viewer, ignored -> new HashMap<>());
                for (var s : row.getValue().values()) {
                    var t = s.target;
                    if (viewer == t || viewer.isAlliedTo(t)) continue;
                    var previous = entries.get(t.getUUID());
                    if (previous == null || previous.expiresAt < s.until)
                        entries.put(t.getUUID(), new Entry(t.getId(), t.getUUID(), s.until,
                                s.improved ? Math.clamp(t.getHealth() / Math.max(1f, t.getMaxHealth()), 0f, 1f) : -1f,
                                s.improved ? Math.max(0f, t.getHealth()) : -1f,
                                s.improved ? Math.max(1f, t.getMaxHealth()) : -1f, s.anchor));
                }
            }
        }
        for (var viewer : players.getPlayers()) {
            var entries = byViewer.get(viewer);
            var old = SENT.get(viewer.getUUID());
            if ((entries == null || entries.isEmpty()) && old == null) continue;
            List<Entry> sorted = entries == null ? List.of() : new ArrayList<>(entries.values());
            if (!sorted.isEmpty()) sorted.sort(Comparator.comparingInt(Entry::entityId));
            var packet = new Packet(viewer.level().dimension().identifier(), List.copyOf(sorted.subList(0, Math.min(sorted.size(), 512))));
            if (!packet.equals(old) && ServerPlayNetworking.canSend(viewer, Packet.TYPE))
                ServerPlayNetworking.send(viewer, packet);
            if (sorted.isEmpty()) SENT.remove(viewer.getUUID()); else SENT.put(viewer.getUUID(), packet);
        }
    }

    private VantageMarks() {}
}
