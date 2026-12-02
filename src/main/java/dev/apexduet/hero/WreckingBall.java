package dev.apexduet.hero;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;

final class WreckingBall implements MaggieField.Cast {
    static final int FLIGHT_TICKS = 8 * 20;
    static final float MODEL_SCALE = 2.86f;
    private static final double RADIUS = 1.35, BLAST = 3.5;
    private static final int SUBSTEPS = 3;
    private static final double GRAVITY = .112, MAX_BOUNCE = 2.0;
    private static final double STEP = 1.0 / SUBSTEPS;
    private final ServerPlayer owner;
    private final Display.ItemDisplay model;
    private final boolean fireBall;
    private final long launchTick;
    private final Map<UUID, Integer> hitAt = new HashMap<>();
    private final Set<UUID> displaced = new HashSet<>();
    private final Quaternionf orientation = new Quaternionf();
    private Vec3 position, velocity, forward;
    private boolean clearOfThrower, contactFireReleased;
    private double padDistance = 3, magmaDistance = 1.6;
    private int age, lastImpactSound = -8;

    static Vec3 spawnCenter(ServerLevel level, ServerPlayer owner, Vec3 aim) {
        Vec3 eye = owner.getEyePosition();
        Vec3 heading = aim.horizontal().normalize();
        if (heading.lengthSqr() < .01) heading = Vec3.directionFromRotation(0, owner.getYRot()).horizontal().normalize();
        for (double distance : new double[]{1.52, .76, 0}) {
            Vec3 center = eye.add(heading.scale(distance));
            double y = Math.max(owner.getY() + RADIUS + .025, eye.y - .18 + .3 * aim.y);
            for (double lift : new double[]{0, .3, .62}) {
                Vec3 at = new Vec3(center.x, y + lift, center.z);
                if (!MaggieField.loaded(level, at) || MaggieField.trace(level, eye, at).getType() != HitResult.Type.MISS) continue;
                var box = AABB.ofSize(at, 2 * RADIUS, 2 * RADIUS, 2 * RADIUS);
                if (level.noBlockCollision(null, box) && level.noBorderCollision(owner, box)) return at;
            }
        }
        return null;
    }

    WreckingBall(ServerPlayer owner, Display.ItemDisplay model, Vec3 position, Vec3 aim, boolean fireBall, long launchTick) {
        this.owner = owner;
        this.model = model;
        this.position = position;
        this.fireBall = fireBall;
        this.launchTick = launchTick;
        Vec3 ground = aim.horizontal().normalize();
        if (ground.lengthSqr() < .01) ground = Vec3.directionFromRotation(0, owner.getYRot()).horizontal().normalize();
        this.forward = ground;
        double speed = .92 * Math.max(.53, aim.horizontalDistance());
        double maxRise = Math.clamp(MAX_BOUNCE + owner.getY() + RADIUS - position.y, 0, MAX_BOUNCE);
        double lift = Math.min(.49 + aim.y * .49, Math.sqrt(2 * GRAVITY * maxRise));
        this.velocity = ground.scale(speed).add(0, lift, 0);
        orientation.set(FieldModels.facing(aim));
    }

    @Override public boolean step(ServerLevel level, MaggieField.Field field) {
        if (model.isRemoved() || owner.isRemoved() || owner.level() != level || !MaggieField.loaded(level, position)) return false;
        if (level.getGameTime() - launchTick <= age) return true;
        age++;
        boolean hitThisTick = false;
        for (int i = 0; i < SUBSTEPS; i++) {
            Vec3 start = position;
            var request = velocity.scale(STEP).add(0, -.5 * GRAVITY * STEP * STEP, 0);
            var travel = loadedTravel(level, start, request);
            var box = AABB.ofSize(start, 2 * RADIUS, 2 * RADIUS, 2 * RADIUS);
            var delta = collide(level, box, travel);
            boolean hitX = blocked(request.x, delta.x), hitY = blocked(request.y, delta.y);
            boolean hitZ = blocked(request.z, delta.z), ground = hitY && request.y < 0;
            boolean lip = (hitX || hitZ) && travel.equals(request) && lowLedge(level, box, request);
            boolean wall = !lip && (hitX || hitZ);
            position = start.add(delta);
            double vx = hitX && !lip ? -.89 * velocity.x : velocity.x;
            double vz = hitZ && !lip ? -.89 * velocity.z : velocity.z;
            double vy = velocity.y - GRAVITY * STEP;
            if (ground) vy = Math.sqrt(2.0 * GRAVITY * MAX_BOUNCE);
            else if (hitY) vy = -Math.abs(vy) * .3;
            Vec3 flat = new Vec3(vx, 0, vz);
            if (flat.lengthSqr() > .00001) forward = flat.normalize();
            double speed = Math.max(.58, flat.length() * (ground ? .988 : .9996));
            velocity = forward.scale(speed).add(0, vy, 0);
            if ((wall || ground) && age - lastImpactSound >= 4) {
                lastImpactSound = age;
                ApexAudio.at(level, position.add(0, ground ? -RADIUS + .1 : 0, 0), "maggie.ball.bounce",
                        wall ? .85f : .74f, wall ? .93f : 1.07f);
            }
            double rolled = delta.horizontalDistance();
            if (rolled > .0001) {
                orientation.premul(new Quaternionf().rotationAxis((float)(rolled / RADIUS),
                        (float)(delta.z / rolled), 0, (float)(-delta.x / rolled))).normalize();
            }
            if (!hitThisTick && (age < FLIGHT_TICKS || i < SUBSTEPS - 1) && contact(level, start, position)) {
                hitThisTick = true;
                field.flash(level, position.add(forward.scale(RADIUS)), FieldModels.facing(forward), MaggieVisual.IMPACT, .8f, 8);
                if (age != lastImpactSound) {
                    lastImpactSound = age;
                    ApexAudio.at(level, position, "maggie.ball.bounce", .95f, .85f);
                }
                shockwave(level);
                if (fireBall && !contactFireReleased) {
                    contactFireReleased = true;
                    scatterFire(level, field);
                }
            }
            trail(level, field, rolled);
        }
        if (age >= FLIGHT_TICKS) {
            shatter(level, field);
            return false;
        }
        FieldModels.pose(model, position, new Quaternionf(orientation), MODEL_SCALE);
        return true;
    }

    // At a simulation boundary reflect the blocked axes, rather than dropping a live ball.
    private static Vec3 loadedTravel(ServerLevel level, Vec3 start, Vec3 request) {
        if (MaggieField.loaded(level, start.add(request))) return request;
        double x = MaggieField.loaded(level, start.add(request.x, 0, 0)) ? request.x : 0;
        double y = MaggieField.loaded(level, start.add(0, request.y, 0)) ? request.y : 0;
        double z = MaggieField.loaded(level, start.add(x, y, request.z)) ? request.z : 0;
        return new Vec3(x, y, z);
    }

    private static boolean blocked(double requested, double actual) { return Math.abs(requested - actual) > .00001; }

    private static Vec3 collide(ServerLevel level, AABB box, Vec3 request) {
        return Entity.collideBoundingBox(CollisionContext.empty(), request, box, level, List.of());
    }

    private boolean lowLedge(ServerLevel level, AABB box, Vec3 request) {
        // Don't reverse on a stair riser that the current/next hop can clear. Nothing is teleported up.
        double lift = 1.04;
        if (collide(level, box, new Vec3(0, lift, 0)).y < lift - .001) return false;
        var moved = collide(level, box.move(0, lift, 0), request.horizontal());
        return !blocked(request.x, moved.x) && !blocked(request.z, moved.z);
    }

    private boolean contact(ServerLevel level, Vec3 from, Vec3 to) {
        var swept = new AABB(from, to).inflate(RADIUS + .35);
        if (!clearOfThrower && !owner.getBoundingBox().inflate(RADIUS + .26).contains(from)) clearOfThrower = true;
        return level.getEntitiesOfClass(LivingEntity.class, swept,
                e -> e.isAlive() && !e.isSpectator() && (e != owner || clearOfThrower) && mayHit(e)).stream().anyMatch(e -> {
                    var body = e.getBoundingBox().inflate(RADIUS + .26);
                    return (body.contains(from) || body.clip(from, to).isPresent() || body.contains(to))
                            && visible(level, to, e);
                });
    }

    private void trail(ServerLevel level, MaggieField.Field field, double rolled) {
        padDistance += rolled;
        magmaDistance += rolled;
        if (padDistance < 2.65 && (!fireBall || magmaDistance < 1.6)) return;
        // Project onto the real ground under the flight path: no floating pucks over drops.
        var floor = MaggieField.trace(level, position, position.add(0, -RADIUS - MAX_BOUNCE - .35, 0));
        if (floor.getType() == HitResult.Type.MISS || floor.getDirection() != net.minecraft.core.Direction.UP) return;
        var surface = floor.getLocation();
        if (padDistance >= 2.65) {
            var pad = FieldModels.pad(level, surface, forward);
            if (pad != null) field.pads.add(new MaggieField.Puck(surface, pad, level.getGameTime() + 400));
            padDistance %= 2.65;
        }
        if (fireBall && magmaDistance >= 1.6) {
            addFire(level, field, surface.add(0, .15, 0), new HashSet<>());
            magmaDistance %= 1.6;
        }
    }

    private boolean mayHit(LivingEntity target) {
        return age - hitAt.getOrDefault(target.getUUID(), -40) >= 40;
    }

    private static boolean visible(ServerLevel level, Vec3 source, LivingEntity target) {
        var box = target.getBoundingBox();
        return box.contains(source)
                || MaggieField.trace(level, source, box.getCenter()).getType() == HitResult.Type.MISS
                || MaggieField.trace(level, source, target.getEyePosition()).getType() == HitResult.Type.MISS;
    }

    private void shatter(ServerLevel level, MaggieField.Field field) {
        field.flash(level, position, new Quaternionf(), MaggieVisual.BLAST, (float)BLAST, 15);
        BallDebris.scatter(level, field, position, forward, 9);
        ApexAudio.at(level, position, "maggie.ball.explode", 1.35f, 1f);
        shockwave(level);
        if (fireBall) scatterFire(level, field);
    }

    private void shockwave(ServerLevel level) {
        var reach = AABB.ofSize(position, BLAST * 2, BLAST * 2, BLAST * 2);
        for (var target : level.getEntitiesOfClass(LivingEntity.class, reach, e -> e.isAlive() && !e.isSpectator())) {
            double d = Math.sqrt(target.getBoundingBox().distanceToSqr(position));
            if (d >= BLAST || !mayHit(target) || !visible(level, position, target)) continue;
            hitAt.put(target.getUUID(), age);
            double strength = 1 - d / BLAST;
            if (MaggieField.canDamage(owner, target))
                MaggieField.hit(level, MaggieField.IMPACT, model, owner, target, (float)(1 + 4 * strength));
            if (!displaced.add(target.getUUID())) continue;
            // Do not use vanilla explosions: no terrain changes, and a target is shell-shocked once per ball.
            var away = target.position().subtract(position).horizontal().normalize();
            if (away.lengthSqr() < .01) away = forward;
            double impulse = .63 + strength * .57;
            target.push(away.x * impulse, .22 + .18 * strength, away.z * impulse);
            target.needsSync = true;
            if (target instanceof ServerPlayer player)
                player.connection.send(new ClientboundSetEntityMotionPacket(player));
            MaggieStun.apply(target, owner);
        }
    }

    private void scatterFire(ServerLevel level, MaggieField.Field field) {
        var occupied = new HashSet<BlockPos>();
        addFire(level, field, position, occupied);
        var side = new Vec3(-forward.z, 0, forward.x);
        for (Vec3 ray : new Vec3[]{forward, forward.reverse(), side, side.reverse()}) {
            for (int n = 1; n <= 3; n++) {
                var from = position.add(0, .14, 0);
                var to = from.add(ray.scale(n * 1.2));
                if (!MaggieField.loaded(level, to) || MaggieField.trace(level, from, to).getType() != HitResult.Type.MISS) break;
                addFire(level, field, to, occupied);
            }
        }
    }

    private void addFire(ServerLevel level, MaggieField.Field field, Vec3 point, Set<BlockPos> occupied) {
        var floor = MaggieField.trace(level, point.add(0, .15, 0), point.add(0, -3.2, 0));
        if (floor.getType() == HitResult.Type.MISS || !occupied.add(floor.getBlockPos())) return;
        Vec3 surface = floor.getLocation().add(0, .021, 0);
        if (!level.getFluidState(BlockPos.containing(surface)).isEmpty()) return;
        long now = level.getGameTime();
        var display = FieldModels.effect(level, surface, new Quaternionf(), MaggieVisual.MAGMA, now, .81f, 100f);
        if (display != null) field.patches.add(new MaggieField.HotSpot(owner, surface, now + 100, display));
    }

    @Override public void close() { if (!model.isRemoved()) model.discard(); }
}
