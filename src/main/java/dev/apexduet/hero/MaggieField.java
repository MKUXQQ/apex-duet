package dev.apexduet.hero;

import dev.apexduet.Duet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;

public final class MaggieField {
    public static final int MAX_WALL = 13;
    public static final int DRILL_RANGE = 80;
    static final double EPS = .0001;
    static final ResourceKey<DamageType> HEAT = ResourceKey.create(Registries.DAMAGE_TYPE, Duet.id("riot_drill"));
    static final ResourceKey<DamageType> IMPACT = ResourceKey.create(Registries.DAMAGE_TYPE, Duet.id("wrecking_ball"));
    private static final AttributeModifier PUCK_SPEED = new AttributeModifier(Duet.id("wrecking_ball_sprint"), .30,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<ServerLevel, Field> FIELDS = new IdentityHashMap<>();

    private MaggieField() {}

    public static void init() {
        MaggieStun.init();
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var field = FIELDS.get(level);
            if (field != null && field.tick(level)) FIELDS.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var field = FIELDS.remove(level);
            if (field != null) field.close();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            FIELDS.values().forEach(Field::close);
            FIELDS.clear();
        });
    }

    static boolean drill(ServerPlayer owner, Vec3 aim, boolean big, boolean extraCharge) {
        var level = owner.level();
        Vec3 start = owner.getEyePosition();
        var target = DrillTrace.pick(owner, start, aim);
        var model = FieldModels.item(level, HeroItems.DRILL, start, FieldModels.facing(aim), -1);
        if (model == null) return false;
        field(level).casts.add(new Drill(owner, model, start, aim, target, big, extraCharge));
        ApexAudio.at(level, start, "maggie.drill.fire", 1f, 1f);
        return true;
    }

    public static boolean ball(ServerPlayer owner, boolean fireBall) {
        var level = owner.level();
        var aim = owner.getLookAngle().normalize();
        Vec3 start = WreckingBall.spawnCenter(level, owner, aim);
        if (start == null) return false;
        long launchTick = level.getGameTime();
        var model = FieldModels.item(level, HeroItems.BALL, start,
                FieldModels.facing(aim), launchTick + WreckingBall.FLIGHT_TICKS);
        if (model == null) return false;
        field(level).casts.add(new WreckingBall(owner, model, start, aim, fireBall, launchTick));
        ApexAudio.at(level, start, "maggie.ball.throw", 1.05f, 1f);
        return true;
    }

    public static boolean fortified(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return false;
        var field = FIELDS.get(level);
        if (field == null) return false;
        var boost = field.boosts.get(target.getUUID());
        return boost != null && boost.player == target && boost.until > level.getGameTime();
    }

    public static boolean canDamage(ServerPlayer owner, LivingEntity target) {
        if (owner == target || target.isSpectator() || !target.isAlive() || owner.level() != target.level()
                || target.isAlliedTo(owner)) return false;
        return !(target instanceof Player player) ||
                (!player.isCreative() && owner.level().isPvpAllowed() && owner.canHarmPlayer(player));
    }

    public static double previewDepth(Player owner) {
        Vec3 aim = owner.getLookAngle().normalize();
        var target = DrillTrace.pick(owner, owner.getEyePosition(), aim);
        return target.wall() ? DrillTrace.depth(owner.level(), target.point(), aim) : Double.NaN;
    }

    static BlockHitResult trace(Level level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    static void hit(ServerLevel level, ResourceKey<DamageType> type, Entity source, ServerPlayer owner,
                    LivingEntity target, float damage) {
        var holder = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(type);
        target.hurtServer(level, new DamageSource(holder, source, owner), damage);
    }

    static boolean loaded(Level level, Vec3 position) {
        var block = BlockPos.containing(position);
        return !level.isOutsideBuildHeight(block) && level.hasChunkAt(block)
                && level.getWorldBorder().isWithinBounds(block);
    }

    private static Field field(ServerLevel level) { return FIELDS.computeIfAbsent(level, key -> new Field()); }

    interface Cast {
        boolean step(ServerLevel level, Field field);
        void close();
    }

    static final class Field {
        final List<Cast> casts = new ArrayList<>();
        final List<Puck> pads = new ArrayList<>();
        final List<HotSpot> patches = new ArrayList<>();
        final List<Flash> flashes = new ArrayList<>();
        final List<BallDebris> debris = new ArrayList<>();
        final Map<UUID, Boost> boosts = new HashMap<>();
        final Map<UUID, Long> lastPatchDamage = new HashMap<>();
        void flash(ServerLevel level, Vec3 pos, Quaternionf rotation, int kind, float radius, int duration) {
            long now = level.getGameTime();
            var display = FieldModels.effect(level, pos, rotation, kind, now, radius, duration);
            if (display != null) flashes.add(new Flash(display, now + duration));
        }

        boolean tick(ServerLevel level) {
            long now = level.getGameTime();
            casts.removeIf(cast -> {
                if (cast.step(level, this)) return false;
                cast.close();
                return true;
            });
            pads.removeIf(pad -> !pad.step(level, this, now));
            patches.removeIf(patch -> !patch.step(level, this, now));
            debris.removeIf(shard -> !shard.step(level));
            flashes.removeIf(effect -> {
                if (effect.until > now && !effect.model.isRemoved()) return false;
                effect.model.discard();
                return true;
            });
            boosts.values().removeIf(b -> {
                boolean active = b.until > now && !b.player.isRemoved() && b.player.isAlive() && b.player.level() == level;
                setSprintSpeed(b.player, active && b.player.isSprinting());
                return !active;
            });
            lastPatchDamage.values().removeIf(until -> until <= now);
            return casts.isEmpty() && pads.isEmpty() && patches.isEmpty() && flashes.isEmpty() && debris.isEmpty()
                    && boosts.isEmpty() && lastPatchDamage.isEmpty();
        }

        void close() {
            casts.forEach(Cast::close);
            pads.forEach(p -> p.model.discard());
            patches.forEach(p -> p.model.discard());
            flashes.forEach(e -> e.model.discard());
            debris.forEach(BallDebris::close);
            boosts.values().forEach(b -> setSprintSpeed(b.player, false));
        }
    }

    private static void setSprintSpeed(ServerPlayer target, boolean enabled) {
        var attr = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        if (enabled && !attr.hasModifier(PUCK_SPEED.id())) attr.addTransientModifier(PUCK_SPEED);
        if (!enabled && attr.hasModifier(PUCK_SPEED.id())) attr.removeModifier(PUCK_SPEED.id());
    }

    private record Boost(ServerPlayer player, long until) {}
    private record Flash(Display.ItemDisplay model, long until) {}

    static final class Puck {
        final Vec3 pos;
        final Display.ItemDisplay model;
        final long expires;
        final Map<UUID, Long> next = new HashMap<>();
        Puck(Vec3 pos, Display.ItemDisplay model, long expires) {
            this.pos = pos;
            this.model = model;
            this.expires = expires;
        }
        boolean step(ServerLevel level, Field field, long now) {
            if (model.isRemoved() || now >= expires || !loaded(level, pos)) {
                model.discard();
                return false;
            }
            var area = AABB.ofSize(pos.add(0, .26, 0), 1.28, .58, 1.28);
            for (var player : level.getEntitiesOfClass(ServerPlayer.class, area, p -> p.isAlive() && !p.isSpectator())) {
                UUID id = player.getUUID();
                if (next.getOrDefault(id, 0L) > now) continue;
                next.put(id, now + 120);
                field.boosts.put(id, new Boost(player, now + 70));
                ApexAudio.at(level, pos, "maggie.pad.boost", .57f, 1f);
                FieldModels.effectArgs(model, MaggieVisual.PUCK, expires - 400,
                        (float)Math.floorMod(now, 24000), 0);
            }
            return true;
        }
    }

    record HotSpot(ServerPlayer owner, Vec3 pos, long expires, Display.ItemDisplay model) {
        boolean step(ServerLevel level, Field field, long now) {
            if (now >= expires || owner.isRemoved() || owner.level() != level || model.isRemoved() || !loaded(level, pos)) {
                model.discard();
                return false;
            }
            if (now % 4 == 0) {
                var bounds = AABB.ofSize(pos.add(0, .35, 0), 1.65, .75, 1.65);
                for (var target : level.getEntitiesOfClass(LivingEntity.class, bounds, e -> canDamage(owner, e))) {
                    UUID id = target.getUUID();
                    if (field.lastPatchDamage.getOrDefault(id, 0L) > now) continue;
                    field.lastPatchDamage.put(id, now + 10);
                    hit(level, HEAT, owner, owner, target, 1f);
                }
            }
            return true;
        }
    }

    private static final class Drill implements Cast {
        final ServerPlayer owner;
        final Display.ItemDisplay model;
        final DrillTrace.Target target;
        final Vec3 direction;
        final Quaternionf rotation;
        final double length, radius;
        final int life;
        Vec3 pos, face, nozzle;
        Display.ItemDisplay flame;
        Vec3 flameOrigin;
        float flameLength = -1;
        long attached;
        boolean inWall;
        int burnTicks;
        double travelled;

        Drill(ServerPlayer owner, Display.ItemDisplay model, Vec3 pos, Vec3 aim,
              DrillTrace.Target target, boolean big, boolean extra) {
            this.owner = owner;
            this.model = model;
            this.pos = pos;
            this.target = target;
            this.direction = aim;
            this.rotation = FieldModels.facing(aim);
            this.length = big ? MaggieVisual.BIG_JET_LENGTH : MaggieVisual.JET_LENGTH;
            this.radius = big ? MaggieVisual.BIG_JET_RADIUS : MaggieVisual.JET_RADIUS;
            this.life = extra ? 135 : 180;
        }

        @Override public boolean step(ServerLevel level, Field field) {
            if (model.isRemoved() || owner.isRemoved() || owner.level() != level || !loaded(level, pos)) return false;
            if (face == null) {
                double remaining = target.distance() - travelled;
                double step = Math.min(3.35, remaining);
                boolean arriving = remaining <= step + EPS;
                Vec3 to = arriving ? target.point() : pos.add(direction.scale(step));
                if (!loaded(level, to)) return false;
                // Peek past the booked point so an impact exactly on a block face isn't rounded to a miss.
                var hit = trace(level, pos, arriving ? to.add(direction.scale(EPS)) : to);
                inWall = hit.getType() != HitResult.Type.MISS;
                if (!arriving && !inWall) {
                    pos = to;
                    travelled += step;
                    FieldModels.pose(model, pos, rotation);
                    return true;
                }
                face = inWall ? hit.getLocation() : to;
                if (!inWall && target.wall()) return false;
                pos = face.add(direction.scale(inWall ? -.09 : -.591));
                attached = level.getGameTime();
                FieldModels.itemClock(model, HeroItems.DRILL, attached);
                FieldModels.pose(model, pos, rotation);
                field.flash(level, pos, FieldModels.facing(direction.reverse()), MaggieVisual.IMPACT, inWall ? .58f : .39f, 10);
                if (inWall) ApexAudio.at(level, face, "maggie.drill.impact", .9f, 1f);
            }
            if (burnTicks >= life) return false;
            if (burnTicks % 4 == 0) {
                double depth = inWall ? DrillTrace.depth(level, face, direction) : 0;
                if (inWall && depth == 0) return false;
                nozzle = depth < 0 ? null : face.add(direction.scale(inWall ? depth + .012 : .015));
                if (nozzle != null) {
                    jet(level);
                    if (flame != null && burnTicks % 40 == 0)
                        ApexAudio.at(level, nozzle, "maggie.drill.burn", .78f, 1f);
                }
                else hideFlame();
            }
            burnTicks++;
            return true;
        }

        private void jet(ServerLevel level) {
            Vec3 end = nozzle.add(direction.scale(length));
            var obstruction = trace(level, nozzle, end);
            if (obstruction.getType() != HitResult.Type.MISS) end = obstruction.getLocation();
            double depth = nozzle.distanceTo(end);
            if (depth <= .035) { hideFlame(); return; }
            float renderLength = (float)depth;
            if (flame == null || flame.isRemoved()) {
                flame = FieldModels.effect(level, nozzle, rotation, MaggieVisual.JET, attached, renderLength, (float)radius);
                flameOrigin = nozzle;
                flameLength = renderLength;
            } else {
                if (nozzle.distanceToSqr(flameOrigin) > EPS * EPS) {
                    FieldModels.pose(flame, nozzle, rotation);
                    flameOrigin = nozzle;
                }
                if (Math.abs(flameLength - renderLength) > .001) {
                    FieldModels.effectArgs(flame, MaggieVisual.JET, attached, renderLength, (float)radius);
                    flameLength = renderLength;
                }
            }
            double rx = radius * Math.sqrt(Math.max(0, 1 - direction.x * direction.x));
            double ry = radius * Math.sqrt(Math.max(0, 1 - direction.y * direction.y));
            double rz = radius * Math.sqrt(Math.max(0, 1 - direction.z * direction.z));
            var bounds = new AABB(nozzle, end).inflate(rx, ry, rz);
            for (var target : level.getEntitiesOfClass(LivingEntity.class, bounds, e ->
                    e==owner ? owner.isAlive()&&!owner.isCreative()&&!owner.isSpectator() : canDamage(owner,e))) {
                if (DrillTrace.burns(level, target.getBoundingBox(), nozzle, direction, renderLength, (float)radius)) {
                    // Self-burn is an environmental hit even with PvP/team damage disabled; it cannot earn EVO.
                    hit(level, HEAT, model, target==owner?null:owner, target, target==owner?.4f:.8f);
                }
            }
        }

        private void hideFlame() {
            if (flame != null) {
                flame.discard();
                flame = null;
            }
        }

        @Override public void close() {
            hideFlame();
            if (!model.isRemoved()) model.discard();
        }
    }
}
