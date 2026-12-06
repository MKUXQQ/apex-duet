package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class FoxCombatEffects {
    public static final int BLOCK = 1, ENTITY = 2, KILL = 3, FINISHER = 4;
    private static final Map<ServerPlayer, Long> LAST_BLOCK = new WeakHashMap<>();
    private static final double VIEW_RANGE_SQR = 48 * 48;

    public record Packet(Identifier dimension, int attackerId, int victimId, int kind, long tick,
                         Vec3 position, Vec3 normal) implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(Duet.id("fox_combat_fx"));
        public static final StreamCodec<ByteBuf, Packet> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, Packet::dimension, ByteBufCodecs.VAR_INT, Packet::attackerId,
                ByteBufCodecs.VAR_INT, Packet::victimId, ByteBufCodecs.VAR_INT, Packet::kind,
                ByteBufCodecs.VAR_LONG, Packet::tick, Vec3.STREAM_CODEC, Packet::position,
                Vec3.STREAM_CODEC, Packet::normal, Packet::new);
        @Override public Type<Packet> type() { return TYPE; }
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE, Packet.CODEC);
        AttackBlockCallback.EVENT.register((player, level, hand, pos, face) -> {
            if (!(player instanceof ServerPlayer owner) || level != owner.level()
                    || hand != InteractionHand.MAIN_HAND || !wielding(owner)
                    || !owner.mayInteract(owner.level(), pos)) return InteractionResult.PASS;
            if (level.getBlockState(pos).isAir()) return InteractionResult.PASS;
            Vec3 eye = owner.getEyePosition();
            var ray = level.clip(new ClipContext(eye, eye.add(owner.getLookAngle().scale(owner.blockInteractionRange())),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            if (ray.getType() != HitResult.Type.BLOCK || !ray.getBlockPos().equals(pos)
                    || ray.getDirection() != face) return InteractionResult.PASS;
            long now = level.getGameTime();
            Long previous = LAST_BLOCK.get(owner);
            if (previous != null && now >= previous && now - previous < 3) return InteractionResult.PASS;
            LAST_BLOCK.put(owner, now);
            publish(owner, -1, BLOCK, ray.getLocation(), ray.getDirection().getUnitVec3());
            return InteractionResult.PASS;
        });
    }

    public static void acceptedHit(LivingEntity victim, DamageSource source, float dealt) {
        if (!(dealt > 0) || !Float.isFinite(dealt)) return;
        ServerPlayer owner = owner(source);
        if (valid(owner, victim)) entity(owner, victim, ENTITY);
    }

    public static void killed(LivingEntity victim, DamageSource source) {
        ServerPlayer owner = owner(source);
        if (valid(owner, victim) && victim.isDeadOrDying()) entity(owner, victim, KILL);
    }

    // The match host must call this explicitly after its own final-kill decision.
    public static void finisher(ServerPlayer killer, LivingEntity victim) {
        if (wielding(killer) && valid(killer, victim) && victim.isDeadOrDying()) entity(killer, victim, FINISHER);
    }

    private static boolean wielding(ServerPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator()
                && player.getMainHandItem().is(Duet.FOX_BLADES);
    }

    private static ServerPlayer owner(DamageSource source) {
        return source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof ServerPlayer player
                && wielding(player) ? player : null;
    }

    private static boolean valid(ServerPlayer owner, LivingEntity victim) {
        return owner != null && victim != null && owner != victim && !victim.isSpectator()
                && owner.level() == victim.level();
    }

    private static void entity(ServerPlayer owner, LivingEntity victim, int kind) {
        Vec3 center = victim.getBoundingBox().getCenter(), eye = owner.getEyePosition();
        // Damage has no mesh contact point; place the confirmed hit on the visible bounding-box surface.
        Vec3 point = victim.getBoundingBox().clip(eye, center).orElse(center);
        publish(owner, victim.getId(), kind, point, eye.subtract(center));
    }

    private static void publish(ServerPlayer owner, int victim, int kind, Vec3 point, Vec3 normal) {
        if (!finite(point)) return;
        double lengthSqr = normal.lengthSqr();
        Vec3 unit = finite(normal) && Double.isFinite(lengthSqr) && lengthSqr > .00000001
                ? normal.scale(1 / Math.sqrt(lengthSqr)) : new Vec3(0, 1, 0);
        var level = owner.level();
        var packet = new Packet(level.dimension().identifier(), owner.getId(), victim, kind, level.getGameTime(), point, unit);
        for (ServerPlayer viewer : level.players())
            if ((viewer == owner || viewer.distanceToSqr(point) <= VIEW_RANGE_SQR)
                    && ServerPlayNetworking.canSend(viewer, Packet.TYPE)) ServerPlayNetworking.send(viewer, packet);
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }

    private FoxCombatEffects() {}
}
