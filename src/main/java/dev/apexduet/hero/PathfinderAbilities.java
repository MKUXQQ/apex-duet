package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Pathfinder abilities adapted to Minecraft movement while keeping the source action clips. */
public final class PathfinderAbilities {
    public static final int GRAPPLE = 20 * 20, ZIPLINE = HeroState.ULTIMATE;
    public static final int GRAPPLE_CABLE_START = 1, GRAPPLE_CABLE_STOP = 2, ZIPLINE_CABLE_ADD = 3, ZIPLINE_CABLE_REMOVE = 4,
            ZIPLINE_RIDE_UPDATE = 5, ZIPLINE_RIDE_STOP = 6;
    private static final double GRAPPLE_RANGE = 21.0, GRAPPLE_PROJECTILE_SPEED = 4.0, ZIPLINE_RANGE = 80.0;
    private static final double GRAPPLE_MIN_IMPACT_DISTANCE = .45;
    private static final double MIN_GRAPPLE_ROPE_LENGTH = .45, GRAPPLE_ANCHOR_REACHED_DISTANCE = .18;
    static final double GRAPPLE_SPEED_PER_TICK = GRAPPLE_PROJECTILE_SPEED;
    public static final int ZIPLINE_ENERGIZED_TICKS = 20 * 20;
    static final int SUPER_GRAPPLE_WINDOW_TICKS = 4, GRAPPLE_MINIMUM_TRAVEL_TICKS = 4;
    private static final double ZIPLINE_GRAB_RANGE = 1.65;
    // Players hang from the cable; keep the body center below the line instead of
    // snapping the torso through the cable and making the rider look weightless.
    public static final double ZIPLINE_RIDER_DROP = .85;
    static final int MAX_ACTIVE_ZIPLINES_PER_OWNER = 4;
    static final long ZIPLINE_LIFETIME = Long.MAX_VALUE;
    private static final double ZIPLINE_RIDE_SPEED = .72, ZIPLINE_RIDE_ACCELERATION = .12;
    private static final double ZIPLINE_ZIPPY_SPEED = ZIPLINE_RIDE_SPEED * 1.35;
    private static final double ZIPLINE_ZIPPY_ACCELERATION = ZIPLINE_RIDE_ACCELERATION * (800.0 / 700.0);
    private static final double CABLE_VIEW_RANGE = 192.0;
    private static final Map<ServerLevel, List<Zipline>> ZIPLINES = new HashMap<>();
    private static final Map<Long, ZiplineSoundSequence> ZIPLINE_SOUND_SEQUENCES = new HashMap<>();
    private static final Map<UUID, Grapple> GRAPPLES = new HashMap<>();
    private static final Map<UUID, Ride> RIDERS = new HashMap<>();
    private static long nextZiplineId = 1;
    private static final String[] ZIPLINE_DEPLOY_CUES = {"deploy", "expand", "cable_extension", "cable_tension"};
    // Source WAV durations rounded up to whole ticks; each one-shot finishes before the next begins.
    private static final int[] ZIPLINE_DEPLOY_CUE_TICKS = {28, 23, 81, 90};

    public record CablePacket(int kind, Identifier dimension, UUID owner, long lineId,
                              long createdAt, long expiresAt, Vec3 from, Vec3 to, double ropeLength) implements CustomPacketPayload {
        public static final Type<CablePacket> TYPE = new Type<>(Duet.id("pathfinder_cable"));
        public static final StreamCodec<ByteBuf, CablePacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, CablePacket::kind,
                Identifier.STREAM_CODEC, CablePacket::dimension,
                UUIDUtil.STREAM_CODEC, CablePacket::owner,
                ByteBufCodecs.VAR_LONG, CablePacket::lineId,
                ByteBufCodecs.VAR_LONG, CablePacket::createdAt,
                ByteBufCodecs.VAR_LONG, CablePacket::expiresAt,
                Vec3.STREAM_CODEC, CablePacket::from,
                Vec3.STREAM_CODEC, CablePacket::to,
                ByteBufCodecs.DOUBLE, CablePacket::ropeLength,
                CablePacket::new);
        @Override public Type<CablePacket> type() { return TYPE; }
    }

    static final class Grapple {
        final ServerLevel level;
        final Vec3 launchOrigin;
        final Vec3 target;
        Vec3 anchor;
        final long startedAt, flightEndsAt;
        final boolean blockTarget;
        long attachedAt = Long.MAX_VALUE;
        long expiresAt;
        boolean swingSoundPlayed;
        boolean jumpBoosted;
        int viewAwayTicks;
        double ropeLength;
        Entity hookedEntity;
        Vec3 lastCenter;

        Grapple(ServerLevel level, Vec3 launchOrigin, Vec3 target, long startedAt, Vec3 center, boolean blockTarget) {
            this.level = level;
            this.launchOrigin = launchOrigin;
            this.target = target;
            this.anchor = target;
            this.startedAt = startedAt;
            this.flightEndsAt = startedAt + grappleFlightTicks(launchOrigin.distanceTo(target));
            this.blockTarget = blockTarget;
            this.expiresAt = flightEndsAt + 2;
            this.lastCenter = center;
        }

        boolean attached() { return attachedAt != Long.MAX_VALUE; }
        boolean releaseForView(Vec3 eye, Vec3 look) {
            viewAwayTicks = attached() && shouldReleaseForView(eye, anchor, look) ? viewAwayTicks + 1 : 0;
            return viewAwayTicks >= 6;
        }
        boolean boostJump(long now) {
            if (jumpBoosted || !attached() || now < attachedAt || now - attachedAt > SUPER_GRAPPLE_WINDOW_TICKS)
                return false;
            jumpBoosted = true;
            return true;
        }
        Vec3 projectilePosition(long now) {
            return hookProjectilePosition(launchOrigin, target, startedAt, now, GRAPPLE_PROJECTILE_SPEED);
        }
        void latch(long now, Vec3 center) {
            attachedAt = now;
            // A valid latch ends on arrival, release or invalidation, not a short flight timer.
            expiresAt = Long.MAX_VALUE;
            ropeLength = Math.max(MIN_GRAPPLE_ROPE_LENGTH, anchor.distanceTo(center) - .25);
            lastCenter = center;
        }
    }

    private static final class ZiplineSoundSequence {
        final ServerLevel level;
        final Vec3 position;
        int nextCue = 1;
        long nextAt;
        ZiplineSoundSequence(ServerLevel level, Vec3 position, long startedAt) {
            this.level = level;
            this.position = position;
            this.nextAt = startedAt + ZIPLINE_DEPLOY_CUE_TICKS[0];
        }
    }

    record Zipline(long id, ServerPlayer owner, boolean zippy, Vec3 start, Vec3 end, long createdAt, long expiresAt) {
        Vec3 vector() { return end.subtract(start); }
        double lengthSqr() { return vector().lengthSqr(); }
    }
    private record Ride(ServerLevel level, Zipline line, double direction, double speed, Vec3 feet) {}
    public record TetherStep(Vec3 correction, Vec3 velocity) {}
    public record ZiplineStep(Vec3 feet, Vec3 velocity, boolean finished) {}
    record EntityImpact(Entity entity, Vec3 point, double distance) {}

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(CablePacket.TYPE, CablePacket.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(PathfinderAbilities::tick);
        ServerPlayerEvents.JOIN.register(PathfinderAbilities::syncCables);
        EntityTrackingEvents.START_TRACKING.register((entity, viewer) -> {
            if (!(entity instanceof ServerPlayer rider)) return;
            Ride ride = RIDERS.get(rider.getUUID());
            if (ride != null && rider.level() == viewer.level()) tellRideState(viewer, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_START, rider);
        });
        ServerPlayerEvents.LEAVE.register(player -> {
            Grapple grapple = GRAPPLES.get(player.getUUID());
            if (grapple != null) stopGrapple(player.getUUID(), grapple);
            stopRide(player);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            ZIPLINES.remove(level);
            ZIPLINE_SOUND_SEQUENCES.entrySet().removeIf(entry -> entry.getValue().level == level);
            GRAPPLES.entrySet().removeIf(entry -> entry.getValue().level == level);
            RIDERS.entrySet().removeIf(entry -> entry.getValue().line().owner().level() == level);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ZIPLINES.clear(); ZIPLINE_SOUND_SEQUENCES.clear(); GRAPPLES.clear(); RIDERS.clear(); nextZiplineId = 1;
        });
    }

    public static void grapple(ServerPlayer player) {
        if (!usablePathfinder(player)) return;
        long now = player.level().getGameTime();
        HeroState state = Heroes.state(player);
        if (state.pathfinderGrappleCount(now) == 0) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                    "hero.apexduet.pathfinder_grapple_cooldown",
                    Math.max(1, (Math.min(state.drillAt(), state.spareAt()) - now + 19) / 20)));
            return;
        }
        BlockHitResult hit = trace(player, GRAPPLE_RANGE);
        Vec3 launchOrigin = grappleOrigin(player);
        boolean blockTarget = hit.getType() == HitResult.Type.BLOCK
                && !player.level().getBlockState(hit.getBlockPos()).isAir();
        Vec3 target = blockTarget
                ? hit.getLocation() : launchOrigin.add(player.getLookAngle().scale(GRAPPLE_RANGE));
        Vec3 center = bodyCenter(player);

        Grapple old = GRAPPLES.remove(player.getUUID());
        if (old != null) stopGrapple(player.getUUID(), old);
        Grapple grapple = new Grapple((ServerLevel) player.level(), launchOrigin, target, now, center, blockTarget);
        GRAPPLES.put(player.getUUID(), grapple);

        // The charge starts when the hook is fired, even if it misses; the player is not
        // yanked until the travelling projectile reaches a valid anchor.
        Heroes.set(player, state.usePathfinderGrapple(now));
        HeroModelPreference.recordAction(player, HeroModelPreference.ACTION_ABILITY, now);
        player.swing(net.minecraft.world.InteractionHand.MAIN_HAND,
                net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        HeroNetwork.tell(player, HeroNetwork.CAST_PATHFINDER_GRAPPLE, 0);
        ApexAudio.at((ServerLevel) player.level(), launchOrigin, "pathfinder.grapple.fire", 1f, 1f);
        sendCable(player.level(), cable(GRAPPLE_CABLE_START, player, grapple.startedAt, grapple.startedAt,
                grapple.expiresAt, launchOrigin, launchOrigin, -1), launchOrigin, launchOrigin, player);
    }

    public static void zipline(ServerPlayer player) {
        if (!usablePathfinder(player)) return;
        long now = player.level().getGameTime();
        HeroState state = Heroes.state(player);
        if (state.pathfinderZiplineCount(now) == 0) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                    "hero.apexduet.pathfinder_zipline_cooldown",
                    Math.max(1, (state.pathfinderZiplineNextAt(now) - now + 19) / 20)));
            return;
        }
        BlockHitResult hit = trace(player, ZIPLINE_RANGE);
        if (hit.getType() != HitResult.Type.BLOCK || player.level().getBlockState(hit.getBlockPos()).isAir()) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("hero.apexduet.pathfinder_no_anchor"));
            return;
        }
        ServerLevel level = (ServerLevel) player.level();
        Vec3 startBase = standBase(level, player, player.position().add(0, .25, 0));
        Vec3 endBase = hit.getDirection() == net.minecraft.core.Direction.UP ? hit.getLocation()
                : standBase(level, player, hit.getLocation().add(.0, .15, .0).add(
                        hit.getDirection().getStepX() * .30, 0, hit.getDirection().getStepZ() * .30));
        if (startBase == null || endBase == null) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("hero.apexduet.pathfinder_no_anchor"));
            return;
        }
        Vec3 start = ziplineAnchor(startBase);
        Vec3 end = ziplineAnchor(endBase);
        Vec3 span = end.subtract(start);
        double distance = span.length();
        if (distance < 8 || distance > ZIPLINE_RANGE || Math.abs(span.y) > distance * .52) {
            player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("hero.apexduet.pathfinder_zipline_angle"));
            return;
        }
        List<Zipline> lines = ZIPLINES.computeIfAbsent(level, ignored -> new ArrayList<>());
        while (ziplineLimitReached(lines.stream()
                .filter(line -> line.owner().getUUID().equals(player.getUUID())).count())) {
            Zipline oldest = lines.stream().filter(line -> line.owner().getUUID().equals(player.getUUID())).findFirst().orElse(null);
            if (oldest == null) break;
            removeZipline(level, lines, oldest);
        }
        Zipline line = new Zipline(nextZiplineId++, player, state.pathfinderPurple() == 2,
                start, end, now, ZIPLINE_LIFETIME);
        lines.add(line);
        Heroes.set(player, state.usePathfinderZipline(now));
        HeroModelPreference.recordAction(player, HeroModelPreference.ACTION_ULTIMATE, now);
        player.swing(net.minecraft.world.InteractionHand.MAIN_HAND,
                net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        HeroNetwork.tell(player, HeroNetwork.CAST_PATHFINDER_ZIPLINE, 0);
        HeroNetwork.tell(player, HeroNetwork.CAST_SUPER, HeroState.PATHFINDER);
        player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("hero.apexduet.pathfinder_zipline_placed"));
        ApexAudio.at(level, line.start(), "pathfinder.zipline." + ZIPLINE_DEPLOY_CUES[0], 1f, 1f);
        ZIPLINE_SOUND_SEQUENCES.put(line.id(), new ZiplineSoundSequence(level, line.start(), now));
        sendCable(level, cable(ZIPLINE_CABLE_ADD, player, line.id(), line.createdAt(), line.expiresAt(),
                        line.start(), line.end(), 0),
                line.start(), line.end(), player);
    }

    private static Vec3 standBase(ServerLevel level, ServerPlayer player, Vec3 point) {
        BlockHitResult ground = level.clip(new ClipContext(point, point.add(0, -4, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (ground.getType() != HitResult.Type.BLOCK || ground.getDirection() != net.minecraft.core.Direction.UP)
            return null;
        Vec3 base = ground.getLocation();
        return level.noCollision(player, new AABB(base.x - .16, base.y + .03, base.z - .16,
                base.x + .16, base.y + 2.9, base.z + .16)) ? base : null;
    }

    /** Slack stays free; once taut, outward velocity is removed and tension follows the rope toward its anchor. */
    static TetherStep tetherStep(Vec3 anchor, Vec3 center, Vec3 velocity, double ropeLength) {
        Vec3 relative = center.subtract(anchor);
        double distance = relative.length();
        if (!Double.isFinite(distance) || distance < 1e-6 || distance < ropeLength)
            return new TetherStep(Vec3.ZERO, velocity);
        Vec3 away = relative.scale(1.0 / distance);
        double excess = distance - ropeLength;
        Vec3 correction = away.scale(-Math.min(excess, .65));
        double outward = velocity.dot(away);
        Vec3 constrained = outward > 0 ? velocity.subtract(away.scale(outward)) : velocity;
        double tension = Math.clamp(.035 + excess * .055, .035, .22);
        return new TetherStep(correction, constrained.subtract(away.scale(tension)));
    }

    static int grappleFlightTicks(double distance) {
        if (!Double.isFinite(distance) || distance <= 0) return 1;
        return Math.max(1, (int)Math.ceil(distance / GRAPPLE_PROJECTILE_SPEED));
    }

    static boolean validGrappleImpact(double distance) {
        return Double.isFinite(distance) && distance >= GRAPPLE_MIN_IMPACT_DISTANCE && distance <= GRAPPLE_RANGE;
    }

    static boolean grappleMissed(boolean collided, long now, long flightEndsAt) {
        return !collided && now >= flightEndsAt;
    }

    static boolean blockTargetReached(boolean blockTarget, boolean collided, long now, long flightEndsAt) {
        return !collided && blockTarget && now >= flightEndsAt;
    }

    static boolean grappleFlightShouldEnd(boolean impactOccurred, boolean attached, long now, long flightEndsAt) {
        return impactOccurred && !attached || grappleMissed(impactOccurred, now, flightEndsAt);
    }

    static boolean entityBeforeBlock(double entityDistance, double blockDistance) {
        return Double.isFinite(entityDistance) && entityDistance >= 0 && entityDistance < blockDistance;
    }

    private static EntityImpact closestEntityImpact(ServerPlayer owner, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) < 1.0e-10) return null;
        AABB area = new AABB(from, to).inflate(.25);
        EntityImpact closest = null;
        for (Entity entity : owner.level().getEntities(owner, area,
                candidate -> candidate instanceof LivingEntity && candidate.isAlive()
                        && (!(candidate instanceof ServerPlayer other) || !other.isSpectator()))) {
            var point = entity.getBoundingBox().inflate(.12).clip(from, to);
            if (point.isEmpty()) continue;
            double distance = from.distanceTo(point.get());
            if (closest == null || distance < closest.distance())
                closest = new EntityImpact(entity, point.get(), distance);
        }
        return closest;
    }

    private static boolean refreshHookedEntity(Grapple rope) {
        Entity target = rope.hookedEntity;
        if (target == null) return true;
        if (!target.isAlive() || target.isRemoved() || target.level() != rope.level) return false;
        // A player hit by the hook is released from a zipline, while the Pathfinder
        // remains the pulled body just as on an ordinary grapple anchor.
        if (target instanceof ServerPlayer player) dismount(player);
        rope.anchor = target.position().add(0, target.getBbHeight() * .5, 0);
        return true;
    }

    static Vec3 hookProjectilePosition(Vec3 origin, Vec3 target, long firedAt, long now, double speed) {
        Vec3 span = target.subtract(origin);
        double distance = span.length();
        if (distance < 1.0e-9 || now <= firedAt) return origin;
        double travelled = Math.min(distance, Math.max(0, now - firedAt) * speed);
        return origin.add(span.scale(travelled / distance));
    }

    static double reelRope(double currentLength) {
        // Reeling steadily shortens the cable so a latched hook keeps carrying the player
        // instead of only giving the one small impulse made at impact.
        return Math.max(MIN_GRAPPLE_ROPE_LENGTH, currentLength - .045);
    }

    static Vec3 grappleLaunchImpulse(Vec3 velocity, Vec3 anchor, Vec3 center, double length) {
        Vec3 towardAnchor = anchor.subtract(center);
        if (towardAnchor.lengthSqr() < 1.0e-8) return velocity;
        double pull = Math.clamp(.72 + length * .024, .78, 1.22);
        return velocity.scale(.94).add(towardAnchor.normalize().scale(pull));
    }

    static TetherStep swingStep(Vec3 anchor, Vec3 center, Vec3 velocity, Vec3 look, double ropeLength) {
        return swingStep(anchor, center, velocity, look, Vec3.ZERO, ropeLength);
    }

    public static TetherStep swingStep(Vec3 anchor, Vec3 center, Vec3 velocity, Vec3 look,
                                Vec3 movementInput, double ropeLength) {
        Vec3 relative = center.subtract(anchor);
        double distance = relative.length();
        if (!Double.isFinite(distance) || distance < 1.0e-9 || distance < ropeLength)
            return new TetherStep(Vec3.ZERO, velocity);
        Vec3 radial = relative.scale(1.0 / distance);
        double excess = distance - ropeLength;
        Vec3 correction = radial.scale(-Math.min(excess, .65));
        double outwardSpeed = velocity.dot(radial);
        Vec3 tangentVelocity = outwardSpeed > 0 ? velocity.subtract(radial.scale(outwardSpeed)) : velocity;
        Vec3 tangentLook = look.subtract(radial.scale(look.dot(radial)));
        Vec3 viewSteer = tangentLook.lengthSqr() < 1.0e-8 ? Vec3.ZERO : tangentLook.normalize().scale(.035);
        Vec3 tangentInput = movementInput.subtract(radial.scale(movementInput.dot(radial)));
        Vec3 inputSteer = tangentInput.lengthSqr() < 1.0e-8 ? Vec3.ZERO : tangentInput.normalize().scale(.045);
        // Maintain a soft rope constraint while retaining angular/tangential momentum.
        Vec3 tension = radial.scale(-Math.clamp(.035 + excess * .055, .035, .22));
        return new TetherStep(correction, tangentVelocity.add(viewSteer).add(inputSteer).add(tension));
    }

    /** The motor reels even on slack cable; a passive pendulum alone cannot lift a grounded player. */
    public static TetherStep grapplePullStep(Vec3 anchor, Vec3 center, Vec3 velocity, Vec3 look,
                                              Vec3 movementInput, double ropeLength) {
        TetherStep constrained = swingStep(anchor, center, velocity, look, movementInput, ropeLength);
        Vec3 span = anchor.subtract(center);
        double distance = span.length();
        if (!Double.isFinite(distance) || distance < 1e-8) return constrained;
        Vec3 toward = span.scale(1.0 / distance);
        double targetSpeed = Math.clamp(distance * .085, .18, .95);
        double inward = constrained.velocity().dot(toward);
        double acceleration = Math.clamp(targetSpeed - inward, 0, .16);
        return new TetherStep(constrained.correction(), constrained.velocity().add(toward.scale(acceleration)));
    }

    public static Vec3 directionalInput(boolean forward, boolean backward, boolean left, boolean right, float yawDegrees) {
        Vec3 forwardVector = Vec3.directionFromRotation(0, yawDegrees).normalize();
        int front = (forward ? 1 : 0) - (backward ? 1 : 0);
        int side = (left ? 1 : 0) - (right ? 1 : 0);
        Vec3 input = forwardVector.scale(front).add(new Vec3(forwardVector.z, 0, -forwardVector.x).scale(side));
        return input.lengthSqr() < 1.0e-8 ? Vec3.ZERO : input.normalize();
    }

    static boolean shouldReleaseForCrouch(boolean crouchDown) { return crouchDown; }

    static boolean shouldReleaseForView(Vec3 center, Vec3 anchor, Vec3 look) {
        Vec3 toward = anchor.subtract(center);
        return toward.lengthSqr() > 1e-8 && toward.normalize().dot(look.normalize()) < -.5;
    }

    static boolean canSuperGrapple(boolean attached, boolean alive, boolean spectator, boolean pathfinder) {
        return attached && alive && !spectator && pathfinder;
    }

    static boolean canSuperGrapple(boolean attached, boolean alive, boolean spectator, boolean pathfinder,
                                   long attachedAt, long now) {
        return canSuperGrapple(attached, alive, spectator, pathfinder)
                && now >= attachedAt && now - attachedAt <= SUPER_GRAPPLE_WINDOW_TICKS;
    }

    static boolean shouldReleaseAtAnchor(long attachedAt, long now, Vec3 anchor, AABB body) {
        double dx = anchor.x - Math.clamp(anchor.x, body.minX, body.maxX);
        double dy = anchor.y - Math.clamp(anchor.y, body.minY, body.maxY);
        double dz = anchor.z - Math.clamp(anchor.z, body.minZ, body.maxZ);
        return now - attachedAt >= GRAPPLE_MINIMUM_TRAVEL_TICKS
                && dx * dx + dy * dy + dz * dz <= GRAPPLE_ANCHOR_REACHED_DISTANCE * GRAPPLE_ANCHOR_REACHED_DISTANCE;
    }

    static double ziplineInputAlong(Vec3 span, boolean forward, boolean backward, boolean left, boolean right,
                                    float yawDegrees) {
        Vec3 input = directionalInput(forward, backward, left, right, yawDegrees);
        if (input.lengthSqr() < 1.0e-8 || span.lengthSqr() < 1.0e-8) return 0;
        return input.dot(span.normalize());
    }

    static double ziplineSpeedAfterInput(double current, double maximum, double acceleration, double inputAlong) {
        double next = current + acceleration;
        if (Math.abs(inputAlong) > .1) next += acceleration * .35;
        return Math.min(maximum, next);
    }

    static String ziplineDeployCue(int index) { return ZIPLINE_DEPLOY_CUES[index]; }
    static int ziplineDeployCueDurationTicks(int index) { return ZIPLINE_DEPLOY_CUE_TICKS[index]; }

    private static void tickZiplineSoundSequences() {
        Iterator<Map.Entry<Long, ZiplineSoundSequence>> iterator = ZIPLINE_SOUND_SEQUENCES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            ZiplineSoundSequence sequence = entry.getValue();
            if (sequence.nextCue >= ZIPLINE_DEPLOY_CUES.length) { iterator.remove(); continue; }
            long now = sequence.level.getGameTime();
            if (now < sequence.nextAt) continue;
            int cue = sequence.nextCue++;
            ApexAudio.at(sequence.level, sequence.position, "pathfinder.zipline." + ZIPLINE_DEPLOY_CUES[cue], 1f, 1f);
            if (sequence.nextCue >= ZIPLINE_DEPLOY_CUES.length) iterator.remove();
            else sequence.nextAt = now + ZIPLINE_DEPLOY_CUE_TICKS[cue];
        }
    }

    static Vec3 superGrappleImpulse(Vec3 velocity, Vec3 look, Vec3 anchor, Vec3 center) {
        Vec3 radial = anchor.subtract(center).normalize();
        Vec3 tangentLook = look.subtract(radial.scale(look.dot(radial)));
        if (tangentLook.lengthSqr() < 1.0e-8) tangentLook = velocity;
        Vec3 launch = tangentLook.lengthSqr() < 1.0e-8 ? Vec3.ZERO : tangentLook.normalize().scale(.55);
        return velocity.add(launch).add(0, .62, 0);
    }

    /** Keep temporary ziplines usable by nearby players and apply the selected Level 3 behavior. */
    private static void tick(MinecraftServer server) {
        tickZiplineSoundSequences();
        Iterator<Map.Entry<ServerLevel, List<Zipline>>> levels = ZIPLINES.entrySet().iterator();
        while (levels.hasNext()) {
            var entry = levels.next();
            ServerLevel level = entry.getKey();
            List<Zipline> lines = entry.getValue();
            long now = level.getGameTime();
            Iterator<Zipline> lineIt = lines.iterator();
            while (lineIt.hasNext()) {
                Zipline line = lineIt.next();
                if (line.expiresAt() <= now || line.owner().level() != level) {
                    lineIt.remove();
                    broadcastRemove(level, line);
                }
            }
            if (lines.isEmpty()) levels.remove();
        }

        Iterator<Map.Entry<UUID, Grapple>> grapples = GRAPPLES.entrySet().iterator();
        while (grapples.hasNext()) {
            var entry = grapples.next();
            Grapple rope = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            long now = rope.level.getGameTime();
            if (player == null || player.level() != rope.level || !player.isAlive() || player.isSpectator()
                    || !Heroes.state(player).pathfinder() || shouldReleaseForCrouch(player.isShiftKeyDown())
                    || rope.releaseForView(player.getEyePosition(), player.getLookAngle())) {
                if (player != null)
                    ApexAudio.at(rope.level, rope.lastCenter, "pathfinder.grapple.retract", .9f, 1f);
                grapples.remove();
                broadcastRemove(rope.level, cable(GRAPPLE_CABLE_STOP, rope.level.dimension().identifier(), entry.getKey(),
                        0, 0, 0, rope.lastCenter, rope.anchor, rope.ropeLength));
                continue;
            }
            if (!rope.attached()) {
                rope.lastCenter = bodyCenter(player);
                Vec3 previousHook = rope.projectilePosition(now - 1);
                Vec3 hook = rope.projectilePosition(now);
                BlockHitResult collision = rope.level.clip(new ClipContext(previousHook, hook,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                boolean collided = collision.getType() == HitResult.Type.BLOCK
                        && !rope.level.getBlockState(collision.getBlockPos()).isAir();
                EntityImpact entityHit = closestEntityImpact(player, previousHook, hook);
                double blockDistance = collided ? previousHook.distanceTo(collision.getLocation()) : Double.POSITIVE_INFINITY;
                boolean entityFirst = entityHit != null && entityBeforeBlock(entityHit.distance(), blockDistance);
                boolean impactOccurred = entityFirst || collided;
                if (entityFirst) {
                    double length = rope.launchOrigin.distanceTo(entityHit.point());
                    if (validGrappleImpact(length)) {
                        rope.anchor = entityHit.point();
                        rope.hookedEntity = entityHit.entity();
                        if (rope.hookedEntity instanceof ServerPlayer targetPlayer) dismount(targetPlayer);
                        rope.latch(now, bodyCenter(player));
                        player.setDeltaMovement(grappleLaunchImpulse(player.getDeltaMovement(), rope.anchor, rope.lastCenter, length));
                        player.fallDistance = 0;
                        player.needsSync = true;
                        player.syncVelocity = true;
                    }
                } else if (collided) {
                    Vec3 anchor = collision.getLocation();
                    double length = rope.launchOrigin.distanceTo(anchor);
                    if (validGrappleImpact(length)) {
                        rope.anchor = anchor;
                        rope.latch(now, bodyCenter(player));
                        player.setDeltaMovement(grappleLaunchImpulse(player.getDeltaMovement(), anchor, rope.lastCenter, length));
                        player.fallDistance = 0;
                        player.needsSync = true;
                        player.syncVelocity = true;
                    }
                } else if (blockTargetReached(rope.blockTarget, collided, now, rope.flightEndsAt)) {
                    // The projectile endpoint can land exactly on a block boundary, where a
                    // one-tick COLLIDER clip may report MISS. Preserve the authoritative
                    // initial block hit so short downward ground grapples still latch.
                    double length = rope.launchOrigin.distanceTo(rope.target);
                    if (validGrappleImpact(length)) {
                        rope.anchor = rope.target;
                        rope.latch(now, bodyCenter(player));
                        player.setDeltaMovement(grappleLaunchImpulse(player.getDeltaMovement(), rope.anchor, rope.lastCenter, length));
                        player.fallDistance = 0;
                        player.needsSync = true;
                        player.syncVelocity = true;
                    }
                    impactOccurred = true;
                }
                if (rope.attached()) {
                    CablePacket latched = grapplePacket(player, rope);
                    sendCable(player.level(), latched, rope.launchOrigin, rope.anchor, player);
                } else if (!grappleFlightShouldEnd(impactOccurred, rope.attached(), now, rope.flightEndsAt)) {
                    CablePacket flight = cable(GRAPPLE_CABLE_START, player, rope.startedAt, rope.startedAt,
                            rope.expiresAt, rope.launchOrigin, hook, -1);
                    sendCable(player.level(), flight, rope.launchOrigin, hook, player);
                    continue;
                } else {
                    grapples.remove();
                    ApexAudio.at(rope.level, hook, "pathfinder.grapple.retract", .8f, 1f);
                    broadcastRemove(rope.level, cable(GRAPPLE_CABLE_STOP, rope.level.dimension().identifier(), entry.getKey(),
                            0, 0, 0, hook, hook, rope.attached() ? rope.ropeLength : -1));
                    continue;
                }
            }
            boolean hookedEntityAlive = refreshHookedEntity(rope);
            if (!hookedEntityAlive
                    || shouldReleaseAtAnchor(rope.attachedAt, now, rope.anchor, player.getBoundingBox())) {
                grapples.remove();
                ApexAudio.at(rope.level, rope.lastCenter, "pathfinder.grapple.retract", .9f, 1f);
                broadcastRemove(rope.level, cable(GRAPPLE_CABLE_STOP, rope.level.dimension().identifier(), entry.getKey(),
                        0, 0, 0, rope.lastCenter, rope.anchor, rope.ropeLength));
                continue;
            }
            constrainGrapple(player, rope);
            if (rope.hookedEntity != null || now % 2 == 0) {
                CablePacket tether = grapplePacket(player, rope);
                sendCable(rope.level, tether, rope.launchOrigin, rope.anchor, player);
            }
        }

        for (ServerLevel level : server.getAllLevels()) {
            long now = level.getGameTime();
            if (now % 20 == 0) syncNearbyCables(level);
            for (ServerPlayer player : level.players()) {
                if (!player.isAlive() || player.isSpectator()) { dismount(player); continue; }
                HeroState state = Heroes.state(player);
                if (state.pathfinder() && state.pathfinderPurple() == 1 && !player.onGround()) steerAir(player);
                updateRide(player, ZIPLINES.getOrDefault(level, List.of()));
            }
        }
        RIDERS.keySet().removeIf(uuid -> server.getPlayerList().getPlayer(uuid) == null);
    }

    private static void constrainGrapple(ServerPlayer player, Grapple rope) {
        Vec3 center = bodyCenter(player);
        rope.ropeLength = reelRope(rope.ropeLength);
        var input = player.getLastClientInput();
        Vec3 movementInput = directionalInput(input.forward(), input.backward(), input.left(), input.right(), player.getYRot());
        TetherStep step = grapplePullStep(rope.anchor, center, player.getDeltaMovement(), player.getLookAngle(), movementInput, rope.ropeLength);
        if (step.correction().lengthSqr() > 1e-8) {
            player.move(MoverType.SELF, step.correction());
        }
        rope.lastCenter = bodyCenter(player);
        player.setDeltaMovement(step.velocity());
        player.fallDistance = 0;
        player.needsSync = true;
        player.syncVelocity = true;
        Vec3 radial = bodyCenter(player).subtract(rope.anchor).normalize();
        Vec3 tangentVelocity = step.velocity().subtract(radial.scale(step.velocity().dot(radial)));
        Vec3 tangentInput = movementInput.subtract(radial.scale(movementInput.dot(radial)));
        boolean actualSwing = tangentVelocity.lengthSqr() > .025 || tangentInput.lengthSqr() > .1;
        if (!rope.swingSoundPlayed && player.level().getGameTime() - rope.attachedAt >= 2 && actualSwing) {
            ApexAudio.at(rope.level, rope.lastCenter, "pathfinder.grapple.swing", .9f, 1f);
            rope.swingSoundPlayed = true;
        }
    }

    /** Jump input is sent by the client only on its rising edge while the cable is attached. */
    public static void superGrapple(ServerPlayer player) {
        Ride ride = RIDERS.get(player.getUUID());
        if (ride != null) {
            stopRide(player, true);
            player.fallDistance = 0;
            player.needsSync = true;
            player.syncVelocity = true;
            return;
        }
        Grapple rope = GRAPPLES.get(player.getUUID());
        long now = player.level().getGameTime();
        if (rope == null || !rope.attached()) return;
        if (!canSuperGrapple(rope.attached(), player.isAlive(), player.isSpectator(),
                Heroes.state(player).pathfinder()) || !rope.boostJump(now)) return;
        Vec3 velocity = superGrappleImpulse(player.getDeltaMovement(), player.getLookAngle(),
                rope.anchor, bodyCenter(player));
        player.setDeltaMovement(velocity);
        player.fallDistance = 0;
        player.needsSync = true;
        player.syncVelocity = true;
    }

    private static void updateRide(ServerPlayer player, List<Zipline> lines) {
        UUID id = player.getUUID();
        Ride ride = RIDERS.get(id);
        if (ride != null) {
            if (shouldDismountZipline(lines.contains(ride.line()), player.isShiftKeyDown(), player.isAlive())) {
                dismount(player);
                return;
            }
            Zipline line = ride.line();
            Vec3 span = line.vector();
            Vec3 relative = ride.feet().add(0, player.getBbHeight() * .5 + ZIPLINE_RIDER_DROP, 0).subtract(line.start());
            double t = relative.dot(span) / line.lengthSqr();
            if (t < -.02 || t > 1.02) { dismount(player); return; }
            var input = player.getLastClientInput();
            double inputAlong = ziplineInputAlong(span, input.forward(), input.backward(), input.left(), input.right(), player.getYRot());
            double directionSign = ride.direction();
            double speed = ride.speed();
            boolean zippyAlly = player != line.owner() && line.zippy();
            double maximum = zippyAlly ? ZIPLINE_ZIPPY_SPEED : ZIPLINE_RIDE_SPEED;
            double acceleration = zippyAlly ? ZIPLINE_ZIPPY_ACCELERATION : ZIPLINE_RIDE_ACCELERATION;
            if (inputAlong > .12 && directionSign < 0 || inputAlong < -.12 && directionSign > 0) {
                // Bleed speed before reversing, rather than snapping the rider backwards.
                speed = Math.max(0, speed - acceleration * 1.5);
                if (speed <= .01) directionSign = Math.signum(inputAlong);
            } else {
                if (Math.abs(inputAlong) > .12) directionSign = Math.signum(inputAlong);
                speed = ziplineSpeedAfterInput(speed, maximum, acceleration, inputAlong);
            }
            if (t <= .001 && directionSign < 0 || t >= .999 && directionSign > 0) { dismount(player); return; }
            // Advance from the authoritative previous tick, independent of predicted client movement packets.
            var step = ziplineStep(line.start(), line.end(), ride.feet(), player.getBbHeight(), directionSign * speed);
            player.move(net.minecraft.world.entity.MoverType.SELF, step.feet().subtract(player.position()));
            if (step.finished() || player.position().distanceToSqr(step.feet()) > .04) { dismount(player); return; }
            RIDERS.put(id, new Ride(ride.level(), line, directionSign, speed, step.feet()));
            player.setNoGravity(true);
            player.setOnGround(false);
            player.fallDistance = 0;
            player.setDeltaMovement(step.velocity());
            player.needsSync = true;
            player.syncVelocity = true;
            sendRideMovement(player, line, directionSign * speed);
            return;
        }
    }

    /** Mount a nearby deployed zipline on an explicit interaction edge. */
    public static void grabZipline(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isShiftKeyDown()) return;
        Ride current = RIDERS.get(player.getUUID());
        if (current != null) { dismount(player); return; }
        ServerLevel level = (ServerLevel) player.level();
        Vec3 center = player.position().add(0, player.getBbHeight() * .5, 0);
        Zipline line = null;
        double best = Double.POSITIVE_INFINITY;
        for (Zipline candidate : ZIPLINES.getOrDefault(level, List.of())) {
            double score = ziplineAimScore(player.getEyePosition(), player.getLookAngle(), candidate.start(), candidate.end());
            if (score < best) { line = candidate; best = score; }
        }
        if (line == null) return;
        if (GRAPPLES.containsKey(player.getUUID())) stopGrapple(player.getUUID(), GRAPPLES.get(player.getUUID()));
        Vec3 span = line.vector();
        double sign = player.getLookAngle().dot(span) >= 0 ? 1 : -1;
        double speed = Math.max(.18, Math.abs(player.getDeltaMovement().dot(span.normalize())));
        Vec3 mountCenter = line.start().add(span.scale(Math.clamp(
                center.subtract(line.start()).dot(span) / line.lengthSqr(), 0, 1)));
        Vec3 riderCenter = ziplineRiderCenter(mountCenter);
        player.connection.teleport(riderCenter.x, riderCenter.y - player.getBbHeight() * .5, riderCenter.z,
                player.getYRot(), player.getXRot());
        RIDERS.put(player.getUUID(), new Ride(level, line, sign, speed, player.position()));
        player.setNoGravity(true);
        player.fallDistance = 0;
        player.setDeltaMovement(span.normalize().scale(sign * speed));
        player.needsSync = true;
        player.syncVelocity = true;
        sendRideMovement(player, line, sign * speed);
        ApexAudio.at(level, center, "pathfinder.zipline.attach", .8f, 1f);
        broadcastRideState(player, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_START);
    }

    /** Prefer the cable nearest the player when several ziplines overlap their grab range. */
    static Zipline closestZipline(List<Zipline> lines, Vec3 center, double maxDistanceSqr) {
        Zipline closest = null;
        double closestDistanceSqr = maxDistanceSqr;
        for (Zipline line : lines) {
            Vec3 span = line.vector();
            if (span.lengthSqr() < 1e-8) continue;
            double t = Math.clamp(center.subtract(line.start()).dot(span) / line.lengthSqr(), 0, 1);
            Vec3 point = line.start().add(span.scale(t));
            double distanceSqr = center.distanceToSqr(point);
            if (distanceSqr < closestDistanceSqr) {
                closest = line;
                closestDistanceSqr = distanceSqr;
            }
        }
        return closest;
    }

    static Vec3 ziplineRiderCenter(Vec3 cablePoint) {
        return cablePoint.add(0, -ZIPLINE_RIDER_DROP, 0);
    }

    static Vec3 ziplineAnchor(Vec3 base) {
        // The native deployed stand holds the cable overhead, leaving room for a hanging rider.
        return base.add(0, 2.70, 0);
    }

    /** Ray/segment proximity: interaction selects the visible cable in front of the crosshair. */
    public static double ziplineAimScore(Vec3 eye, Vec3 look, Vec3 start, Vec3 end) {
        Vec3 span = end.subtract(start);
        if (span.lengthSqr() < 1e-8 || look.lengthSqr() < 1e-8) return Double.POSITIVE_INFINITY;
        Vec3 ray = look.normalize();
        Vec3 offset = eye.subtract(start);
        double b = ray.dot(span), d = ray.dot(offset), e = span.dot(offset);
        double denominator = span.lengthSqr() - b * b;
        double t = Math.clamp(denominator < 1e-8 ? e / span.lengthSqr()
                : (e - b * d) / denominator, 0, 1);
        Vec3 point = start.add(span.scale(t));
        double forward = point.subtract(eye).dot(ray);
        double distance = eye.distanceToSqr(point);
        double miss = point.distanceToSqr(eye.add(ray.scale(Math.max(0, forward))));
        return forward >= -.15 && forward <= 3.0 && distance <= 3.0 * 3.0 && miss <= .3 * .3
                ? distance + miss * 8 : Double.POSITIVE_INFINITY;
    }

    public static ZiplineStep ziplineStep(Vec3 start, Vec3 end, Vec3 feet, double height, double signedSpeed) {
        Vec3 span = end.subtract(start);
        double length = span.length();
        if (length < 1e-8) return new ZiplineStep(feet, Vec3.ZERO, true);
        Vec3 cable = feet.add(0, height * .5 + ZIPLINE_RIDER_DROP, 0);
        double progress = cable.subtract(start).dot(span) / span.lengthSqr();
        double next = progress + signedSpeed / length;
        Vec3 point = start.add(span.scale(Math.clamp(next, 0, 1)));
        return new ZiplineStep(point.add(0, -height * .5 - ZIPLINE_RIDER_DROP, 0),
                span.scale(signedSpeed / length), next < 0 || next > 1);
    }

    private static void sendRideMovement(ServerPlayer player, Zipline line, double speed) {
        if (ServerPlayNetworking.canSend(player, CablePacket.TYPE))
            ServerPlayNetworking.send(player, cable(ZIPLINE_RIDE_UPDATE, player, line.id(),
                    player.level().getGameTime(), player.level().getGameTime() + 10, line.start(), line.end(), speed));
    }

    private static Vec3 riderCablePoint(ServerPlayer player) {
        return player.position().add(0, player.getBbHeight() * .5 + ZIPLINE_RIDER_DROP, 0);
    }

    static boolean ziplineLimitReached(long ownedCount) {
        return ownedCount >= MAX_ACTIVE_ZIPLINES_PER_OWNER;
    }

    static boolean shouldDismountZipline(boolean lineExists, boolean crouchDown, boolean alive) {
        return !lineExists || crouchDown || !alive;
    }

    static Vec3 ziplineJumpOffVelocity(Vec3 cableVelocity) {
        return cableVelocity.add(0, .42, 0);
    }

    private static void dismount(ServerPlayer player) {
        stopRide(player, false);
    }

    private static void stopRide(ServerPlayer player) {
        stopRide(player, false);
    }

    private static void stopRide(ServerPlayer player, boolean jumpOff) {
        Ride ride = RIDERS.remove(player.getUUID());
        if (ride != null) {
            player.setNoGravity(false);
            player.setDeltaMovement(jumpOff ? ziplineJumpOffVelocity(player.getDeltaMovement())
                    : player.getDeltaMovement().add(0, .28, 0));
            player.needsSync = true;
            player.syncVelocity = true;
            if (ServerPlayNetworking.canSend(player, CablePacket.TYPE))
                ServerPlayNetworking.send(player, cable(ZIPLINE_RIDE_STOP, player, ride.line().id(),
                        0, 0, player.position(), player.position(), 0));
            if (player.level() == ride.level())
                ApexAudio.at(ride.level(), player.position().add(0, player.getBbHeight() * .5, 0),
                        "pathfinder.zipline.detach", .8f, 1f);
            broadcastRideState(ride.level(), player, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_STOP);
            if (player.level() != ride.level())
                broadcastRideState((ServerLevel) player.level(), player, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_STOP);
        }
    }

    private static void tellRideState(ServerPlayer viewer, int code, ServerPlayer rider) {
        tellRideState((ServerLevel) rider.level(), viewer, code, rider);
    }

    private static void broadcastRideState(ServerPlayer rider, int code) {
        if (rider.level() instanceof ServerLevel level) broadcastRideState(level, rider, code);
    }

    private static void broadcastRideState(ServerLevel level, ServerPlayer rider, int code) {
        for (ServerPlayer viewer : level.players()) tellRideState(level, viewer, code, rider);
    }

    private static void tellRideState(ServerLevel level, ServerPlayer viewer, int code, ServerPlayer rider) {
        if (viewer.level() != level) return;
        boolean leavingAnotherDimension = code == HeroNetwork.PATHFINDER_ZIPLINE_RIDE_STOP && rider.level() != level;
        if (!leavingAnotherDimension && viewer != rider
                && viewer.distanceToSqr(rider) > CABLE_VIEW_RANGE * CABLE_VIEW_RANGE) return;
        if (ServerPlayNetworking.canSend(viewer, HeroNetwork.Signal.TYPE))
            ServerPlayNetworking.send(viewer, new HeroNetwork.Signal(code, rider.getId()));
    }

    private static void syncCables(ServerPlayer viewer) {
        ServerLevel level = (ServerLevel) viewer.level();
        for (var entry : GRAPPLES.entrySet()) {
            Grapple rope = entry.getValue();
            if (rope.level != level) continue;
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (owner == null) continue;
            CablePacket packet = grapplePacket(owner, rope);
            sendCable(viewer, packet, packet.from(), packet.to());
        }
        for (Zipline line : ZIPLINES.getOrDefault(level, List.of())) {
            CablePacket packet = cable(ZIPLINE_CABLE_ADD, line.owner(), line.id(), line.createdAt(), line.expiresAt(),
                    line.start(), line.end(), 0);
            sendCable(viewer, packet, line.start(), line.end());
        }
        for (var entry : RIDERS.entrySet()) {
            if (entry.getValue().level() != level) continue;
            ServerPlayer rider = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (rider != null) tellRideState(viewer, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_START, rider);
        }
    }

    private static void syncNearbyCables(ServerLevel level) {
        for (var entry : GRAPPLES.entrySet()) {
            Grapple rope = entry.getValue();
            if (rope.level != level) continue;
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (owner == null) continue;
            CablePacket packet = grapplePacket(owner, rope);
            sendCable(level, packet, packet.from(), packet.to(), owner);
        }
        for (Zipline line : ZIPLINES.getOrDefault(level, List.of())) {
            CablePacket packet = cable(ZIPLINE_CABLE_ADD, line.owner(), line.id(), line.createdAt(), line.expiresAt(),
                    line.start(), line.end(), 0);
            sendCable(level, packet, line.start(), line.end(), line.owner());
        }
        for (var entry : RIDERS.entrySet()) {
            if (entry.getValue().level() != level) continue;
            ServerPlayer rider = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (rider == null) continue;
            for (ServerPlayer viewer : level.players())
                tellRideState(viewer, HeroNetwork.PATHFINDER_ZIPLINE_RIDE_START, rider);
        }
    }

    private static void removeZipline(ServerLevel level, List<Zipline> lines, Zipline line) {
        if (!lines.remove(line)) return;
        ZIPLINE_SOUND_SEQUENCES.remove(line.id());
        broadcastRemove(level, line);
        for (var entry : List.copyOf(RIDERS.entrySet())) {
            if (entry.getValue().line() != line) continue;
            ServerPlayer rider = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (rider == null) RIDERS.remove(entry.getKey());
            else dismount(rider);
        }
    }

    private static CablePacket grapplePacket(ServerPlayer owner, Grapple rope) {
        long now = rope.level.getGameTime();
        if (!rope.attached()) {
            Vec3 tip = rope.projectilePosition(now);
            return cable(GRAPPLE_CABLE_START, owner, rope.startedAt, rope.startedAt, rope.expiresAt,
                    rope.launchOrigin, tip, -1);
        }
        // lineId preserves the shot start; createdAt timestamps this rope-length sample.
        return cable(GRAPPLE_CABLE_START, owner, rope.startedAt, now, rope.expiresAt,
                rope.launchOrigin, rope.anchor, rope.ropeLength);
    }

    private static void broadcastRemove(ServerLevel level, Zipline line) {
        broadcastRemove(level, cable(ZIPLINE_CABLE_REMOVE, level.dimension().identifier(),
                line.owner().getUUID(), line.id(), line.createdAt(), line.expiresAt(),
                line.start(), line.end(), 0));
    }

    private static void stopGrapple(UUID owner, Grapple rope) {
        GRAPPLES.remove(owner, rope);
        ServerPlayer player = rope.level.getServer() == null ? null : rope.level.getServer().getPlayerList().getPlayer(owner);
        broadcastRemove(rope.level, cable(GRAPPLE_CABLE_STOP, rope.level.dimension().identifier(), owner,
                0, 0, 0, rope.lastCenter, rope.anchor, rope.ropeLength));
    }

    private static Vec3 bodyCenter(ServerPlayer player) {
        return player.position().add(0, player.getBbHeight() * .62, 0);
    }

    private static Vec3 grappleOrigin(ServerPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 right = new Vec3(0, 1, 0).cross(look).normalize();
        return player.position().add(0, player.getBbHeight() * .68, 0).subtract(right.scale(.22));
    }

    private static CablePacket cable(int kind, ServerPlayer owner, long lineId, long createdAt, long expiresAt,
                                     Vec3 from, Vec3 to, double ropeLength) {
        return cable(kind, owner.level().dimension().identifier(), owner.getUUID(), lineId,
                createdAt, expiresAt, from, to, ropeLength);
    }

    private static CablePacket cable(int kind, Identifier dimension, UUID owner, long lineId,
                                     long createdAt, long expiresAt,
                                     Vec3 from, Vec3 to, double ropeLength) {
        return new CablePacket(kind, dimension, owner, lineId, createdAt, expiresAt, from, to, ropeLength);
    }

    private static void sendCable(ServerLevel level, CablePacket packet, Vec3 from, Vec3 to, ServerPlayer owner) {
        for (ServerPlayer viewer : level.players()) {
            if (viewer == owner || distanceToSegmentSqr(viewer.getEyePosition(), from, to) <= CABLE_VIEW_RANGE * CABLE_VIEW_RANGE)
                sendCable(viewer, packet, from, to);
        }
    }

    private static void sendCable(ServerPlayer viewer, CablePacket packet, Vec3 from, Vec3 to) {
        if (ServerPlayNetworking.canSend(viewer, CablePacket.TYPE)
                && distanceToSegmentSqr(viewer.getEyePosition(), from, to) <= CABLE_VIEW_RANGE * CABLE_VIEW_RANGE)
            ServerPlayNetworking.send(viewer, packet);
    }

    private static void broadcastRemove(ServerLevel level, CablePacket packet) {
        for (ServerPlayer viewer : level.players())
            if (ServerPlayNetworking.canSend(viewer, CablePacket.TYPE)) ServerPlayNetworking.send(viewer, packet);
    }

    private static double distanceToSegmentSqr(Vec3 point, Vec3 from, Vec3 to) {
        Vec3 span = to.subtract(from);
        double t = span.lengthSqr() < 1e-8 ? 0 : Math.clamp(point.subtract(from).dot(span) / span.lengthSqr(), 0, 1);
        return point.distanceToSqr(from.add(span.scale(t)));
    }

    public static boolean protectedByEnergizedZipline(ServerPlayer player) {
        Ride ride = RIDERS.get(player.getUUID());
        return ride != null && ride.level() == player.level() && player.isAlive() && !player.isSpectator()
                && energized(ride.line().createdAt(), player.level().getGameTime());
    }

    public static boolean energized(long createdAt, long now) {
        return now >= createdAt && now - createdAt < ZIPLINE_ENERGIZED_TICKS;
    }

    private static void steerAir(ServerPlayer player) {
        Vec3 velocity = player.getDeltaMovement();
        Vec3 horizontal = new Vec3(velocity.x, 0, velocity.z);
        if (horizontal.lengthSqr() < .025) return;
        Vec3 forward = new Vec3(player.getLookAngle().x, 0, player.getLookAngle().z);
        if (forward.lengthSqr() < .001) return;
        Vec3 direction = horizontal.normalize().lerp(forward.normalize(), .025).normalize();
        double speed = Math.min(1.15, horizontal.length() * 1.003);
        player.setDeltaMovement(direction.x * speed, velocity.y, direction.z * speed);
        player.needsSync = true;
        player.syncVelocity = true;
    }

    private static BlockHitResult trace(ServerPlayer player, double distance) {
        Vec3 start = player.getEyePosition();
        Vec3 end = start.add(player.getLookAngle().scale(distance));
        return player.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
    }

    private static boolean usablePathfinder(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && Heroes.state(player).pathfinder();
    }

    private PathfinderAbilities() {}
}
