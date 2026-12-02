package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class VantageEffects {
    public static final int SHOT = 1, BEAM = 2, STOP = 3, JET = 4, BOOST = 5;
    public static final int LASER_TICKS = 8 * 20;
    private static final Map<UUID, Beam> BEAMS = new HashMap<>();
    private static final Map<UUID, Long> LAST_JET = new HashMap<>();
    private static final Vec3 UP = new Vec3(0, 1, 0);

    public record Packet(Identifier dimension, UUID owner, int entityId, int kind, long time, long until,
                         Vec3 origin, Vec3 end, boolean impact) implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(Duet.id("vantage_world_fx"));
        static final StreamCodec<ByteBuf, Packet> STREAM = StreamCodec.composite(
                Identifier.STREAM_CODEC, Packet::dimension, UUIDUtil.STREAM_CODEC, Packet::owner,
                ByteBufCodecs.VAR_INT, Packet::entityId, ByteBufCodecs.VAR_INT, Packet::kind,
                ByteBufCodecs.VAR_LONG, Packet::time, ByteBufCodecs.VAR_LONG, Packet::until,
                Vec3.STREAM_CODEC, Packet::origin, Vec3.STREAM_CODEC, Packet::end,
                ByteBufCodecs.BOOL, Packet::impact, Packet::new);
        @Override public Type<Packet> type() { return TYPE; }
    }

    private static final class Beam {
        final ServerLevel level;
        final Set<UUID> watchers = new HashSet<>();
        long until, sampledAt, sentAt;
        Vec3 lastStart, lastEnd;
        boolean lastImpact;
        Beam(ServerLevel level) { this.level = level; }
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE, Packet.STREAM);
        ServerPlayerEvents.LEAVE.register(p -> {
            clearLaser(p);
            LAST_JET.remove(p.getUUID());
            for (var beam : BEAMS.values()) beam.watchers.remove(p.getUUID());
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> BEAMS.values().removeIf(b -> b.level == level));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { BEAMS.clear(); LAST_JET.clear(); });
    }

    public static void shot(ServerPlayer owner, Vec3 end, boolean impact) {
        long now = owner.level().getGameTime();
        Beam beam = BEAMS.get(owner.getUUID());
        if (beam == null || beam.level != owner.level()) {
            if (beam != null) clearLaser(owner);
            beam = new Beam(owner.level());
            BEAMS.put(owner.getUUID(), beam);
        }
        beam.until = now + LASER_TICKS;
        publish(owner, beam, end, impact, true);
    }

    public static void laser(ServerPlayer owner, Vec3 end, boolean impact) {
        Beam beam = BEAMS.get(owner.getUUID());
        if (beam == null) return;
        long now = owner.level().getGameTime();
        if (beam.level != owner.level() || now >= beam.until) { clearLaser(owner); return; }
        if (now - beam.sampledAt >= 2) publish(owner, beam, end, impact, false);
    }

    private static void publish(ServerPlayer p, Beam beam, Vec3 end, boolean impact, boolean shot) {
        long now = beam.level.getGameTime();
        Vec3 eye = p.getEyePosition(), dir = end.subtract(eye);
        if (dir.lengthSqr() < .000001) dir = p.getLookAngle();
        Vec3 start = muzzle(eye, dir.normalize(), p.getYRot(), p.getMainArm() == HumanoidArm.LEFT,
                VantageAbilities.aiming(p), eye.distanceTo(end));
        var wall = MaggieField.trace(beam.level, eye, start);
        if (wall.getType() != HitResult.Type.MISS) start = eye.lerp(wall.getLocation(), .90);
        boolean moved = shot || beam.lastStart == null || start.distanceToSqr(beam.lastStart) > .000036
                || end.distanceToSqr(beam.lastEnd) > .0001 || impact != beam.lastImpact || now - beam.sentAt >= 18;
        var packet = new Packet(beam.level.dimension().identifier(), p.getUUID(), p.getId(), shot ? SHOT : BEAM,
                now, beam.until, start, end, impact);
        double radius = viewRadius(p);
        for (ServerPlayer viewer : beam.level.players()) {
            UUID id = viewer.getUUID();
            if (viewer == p || distanceToSegmentSqr(viewer.getEyePosition(), start, end) <= radius * radius) {
                if (ServerPlayNetworking.canSend(viewer, Packet.TYPE) && (beam.watchers.add(id) || moved))
                    ServerPlayNetworking.send(viewer, packet);
            } else if (beam.watchers.remove(id)) stop(viewer, beam.level, p.getUUID(), p.getId());
        }
        beam.sampledAt = now;
        if (moved) {
            beam.lastStart = start; beam.lastEnd = end; beam.lastImpact = impact; beam.sentAt = now;
        }
    }

    public static void clearLaser(ServerPlayer owner) {
        Beam beam = BEAMS.remove(owner.getUUID());
        if (beam == null) return;
        for (ServerPlayer viewer : beam.level.players())
            if (beam.watchers.contains(viewer.getUUID())) stop(viewer, beam.level, owner.getUUID(), owner.getId());
    }

    private static void stop(ServerPlayer viewer, ServerLevel level, UUID id, int entity) {
        if (ServerPlayNetworking.canSend(viewer, Packet.TYPE))
            ServerPlayNetworking.send(viewer, new Packet(level.dimension().identifier(), id, entity, STOP,
                    level.getGameTime(), 0, Vec3.ZERO, Vec3.ZERO, false));
    }

    public static void thrust(ServerPlayer p, boolean doubleJump) {
        long now = p.level().getGameTime();
        var last = LAST_JET.get(p.getUUID());
        if (!doubleJump && last != null && now >= last && now - last < 3) return;
        LAST_JET.put(p.getUUID(), now);
        Vec3 center = p.position().add(0, p.getBbHeight() * .62, 0);
        Vec3 travel = p.getDeltaMovement();
        if (travel.lengthSqr() < .001) travel = p.getLookAngle();
        var packet = new Packet(p.level().dimension().identifier(), p.getUUID(), p.getId(), doubleJump ? BOOST : JET,
                now, now + (doubleJump ? 9 : 5), center, travel.normalize(), false);
        double radius = Math.min(viewRadius(p), 144);
        for (ServerPlayer viewer : p.level().players())
            if (viewer.distanceToSqr(p) <= radius * radius && ServerPlayNetworking.canSend(viewer, Packet.TYPE))
                ServerPlayNetworking.send(viewer, packet);
    }

    public static Vec3 muzzle(Vec3 eye, Vec3 forward, float yaw, boolean left, boolean aiming, double distance) {
        Vec3 right = Vec3.directionFromRotation(0, yaw).cross(UP).normalize();
        Vec3 up = right.cross(forward).normalize();
        Vec3 offset = forward.scale(aiming ? 1.18 : 1.10).add(right.scale((left ? -1 : 1) * (aiming ? .09 : .20)))
                .add(up.scale(aiming ? -.14 : -.25));
        return eye.add(offset.scale(Math.clamp((distance - .08) / 1.65, 0, 1)));
    }

    private static double viewRadius(ServerPlayer p) {
        return Math.clamp((p.level().getServer().getPlayerList().getViewDistance() + 1) * 16, 96, 528);
    }

    private static double distanceToSegmentSqr(Vec3 x, Vec3 a, Vec3 b) {
        Vec3 d = b.subtract(a);
        double t = d.lengthSqr() < .00001 ? 0 : Math.clamp(x.subtract(a).dot(d) / d.lengthSqr(), 0, 1);
        return x.distanceToSqr(a.x + d.x * t, a.y + d.y * t, a.z + d.z * t);
    }

    private VantageEffects() {}
}
