package dev.apexduet.hero;

import dev.apexduet.hero.mixin.FieldItemAccess;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;

final class VantageEcho {
    static final int COOLDOWN = 17 * 20;
    private static final int HOVER = 0, FLIGHT = 1, RETURN = 2;
    private static final double RANGE = 40, TETHER = 55, SPEED = 21.0 / 20, LANDING_RADIUS = 2.1;
    private final ServerPlayer owner;
    private final ServerLevel level;
    private Display.ItemDisplay model;
    private Vec3 pos, goal, facing;
    private VantageState.EchoTarget marker = VantageState.EchoTarget.NONE;
    private int mode = HOVER, stalled;
    private long launchBy, dashBy, jumpUntil, recallBy;
    private long autoRecallAt;
    private long launchTick, landingUntil;
    private boolean airborne, jumpAirborne;

    VantageEcho(ServerPlayer owner) { this.owner = owner; this.level = owner.level(); }
    VantageState.EchoTarget target(long now) {
        if (model == null || mode == RETURN) marker = VantageState.EchoTarget.NONE;
        else if (marker.id() != model.getId() || (!pos.equals(marker.position()) && (mode == HOVER || now % 3 == 0)))
            marker = new VantageState.EchoTarget(model.getId(), pos);
        return marker;
    }
    long jumpUntil() { return jumpUntil; }
    boolean catchLanding(long now) {
        if (landingUntil == 0 || now > landingUntil) return false;
        landingUntil = 0;
        return true;
    }

    boolean place() {
        if (owner.isPassenger() || owner.isSleeping() || dashBy != 0) return false;
        Vec3 eye = owner.getEyePosition(), aim = owner.getLookAngle().normalize();
        var hit = MaggieField.trace(level, eye, eye.add(aim.scale(RANGE)));
        Vec3 to = hit.getType() == HitResult.Type.MISS ? eye.add(aim.scale(RANGE))
                : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i()).scale(.55));
        for (int i = 0; !free(to) && i < 80; i++) {
            Vec3 back = eye.subtract(to);
            if (back.lengthSqr() < .5) return false;
            to = to.add(back.normalize().scale(.48));
        }
        if (!free(to) || eye.distanceToSqr(to) < 1) return false;
        if (model == null) {
            pos = eye.add(aim.scale(.5));
            if (!free(pos)) pos = eye;
            if (!free(pos)) return false;
            facing = aim;
            model = FieldModels.item(level, HeroItems.ECHO, pos, rotation(aim), -1);
            if (model == null) return false;
        }
        goal = to;
        stalled = 0;
        launchBy = jumpUntil = 0;
        mode(FLIGHT);
        VantageAudio.ECHO_DEPLOY.at(level, pos);
        return true;
    }

    void recall() {
        if (model == null || mode == RETURN) return;
        launchBy = dashBy = jumpUntil = 0;
        recallBy = level.getGameTime() + 80;
        stalled = 0;
        mode(RETURN);
        VantageAudio.ECHO_RECALL.play(owner);
    }

    boolean requestLaunch(long now, long cooldown) {
        if (now < cooldown || launchBy != 0 || dashBy != 0 || owner.isPassenger() || owner.isSleeping()) return false;
        if ((model == null || mode == RETURN) && !place()) return false;
        if (!visible(pos)) return false;
        launchBy = now + 45;
        return true;
    }

    boolean doubleJump(long now) {
        if (jumpUntil == 0 || now >= jumpUntil || landedSinceArrival(now) || owner.isPassenger() || owner.isSleeping()) return false;
        Vec3 forward = Vec3.directionFromRotation(0, owner.getYRot()).normalize();
        var input = owner.getLastClientInput();
        int front = (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0);
        int side = (input.left() ? 1 : 0) - (input.right() ? 1 : 0);
        Vec3 flat = forward.scale(front).add(new Vec3(forward.z, 0, -forward.x).scale(side));
        if (flat.lengthSqr() < .01) flat = forward;
        jumpUntil = dashBy = 0;
        if (moveOwner(flat.normalize().scale(.95).add(0, .57, 0)).lengthSqr() < .015) return false;
        VantageEffects.thrust(owner, true);
        VantageAudio.ECHO_DOUBLE_JUMP.play(owner);
        return true;
    }

    // Reports the tick when the actual launch starts, never when a blocked command is attempted.
    boolean tick(long now) {
        if (landingUntil != 0) {
            if (!owner.onGround()) airborne = true;
            if (now > landingUntil || owner.onGround() && (airborne || now > launchTick + 6)) landingUntil = 0;
        }
        if (model == null) return false;
        if (model.isRemoved() || !MaggieField.loaded(level, pos) || owner.level() != level) { close(); return false; }
        if (mode == RETURN && now >= recallBy) { close(); return false; }
        if (mode == HOVER && autoRecallAt != 0 && now >= autoRecallAt) {
            autoRecallAt = 0;
            recall();
        }
        if (pos.distanceToSqr(owner.getEyePosition()) > TETHER * TETHER && mode != RETURN) recall();
        Vec3 dest = mode == RETURN ? owner.getEyePosition() : goal;
        if (mode != HOVER) {
            Vec3 offset = dest.subtract(pos);
            double distance = offset.length();
            if (distance <= (mode == RETURN ? 1.0 : .08)) {
                if (mode == RETURN) { close(); return false; }
                mode(HOVER);
            } else {
                Vec3 wish = offset.scale(Math.min(mode == RETURN ? 1.7 : 1.35, distance) / distance);
                Vec3 step = collideBat(wish);
                if (step.lengthSqr() < .03 && distance > .5) {
                    stalled++;
                    if (stalled < 14) {
                        Vec3 up = collideBat(new Vec3(0, .32, 0));
                        if (up.y > .1) step = up;
                    } else if (mode == RETURN && stalled > 32) { close(); return false; }
                    else if (mode == FLIGHT) { goal = pos; mode(HOVER); }
                } else stalled = 0;
                if (step.lengthSqr() > .00001) {
                    pos = pos.add(step);
                    facing = facing.scale(.45).add(step.normalize().scale(.55)).normalize();
                    FieldModels.pose(model, pos, rotation(facing));
                }
            }
        } else if (now % 5 == 0) {
            Vec3 look = owner.getEyePosition().subtract(pos).horizontal().normalize();
            if (look.lengthSqr() > .1 && look.dot(facing) < .997) {
                facing = facing.scale(.7).add(look.scale(.3)).normalize();
                FieldModels.pose(model, pos, rotation(facing));
            }
        }
        if (jumpUntil != 0) {
            if (!owner.onGround()) jumpAirborne = true;
            if (now >= jumpUntil || landedSinceArrival(now) || owner.isPassenger() || owner.isSleeping()) jumpUntil = 0;
        }
        if (launchBy != 0) {
            if (now > launchBy || !visible(pos) || owner.isPassenger()) launchBy = 0;
            else if (mode == HOVER || pos.distanceToSqr(goal) < 2.25) {
                launchBy = 0;
                if (pos.distanceToSqr(owner.getEyePosition()) <= LANDING_RADIUS * LANDING_RADIUS) return false;
                dashBy = now + 55;
                launchTick = now;
                landingUntil = now + 200;
                airborne = !owner.onGround();
                advance(now);
                if (dashBy == 0) {
                    landingUntil = 0;
                    return false;
                }
                VantageAudio.ECHO_LAUNCH.play(owner);
                return true;
            }
        }
        if (dashBy != 0) advance(now);
        return false;
    }

    private void advance(long now) {
        if (now >= dashBy || owner.isPassenger() || owner.isSleeping() || !visible(pos)) { dashBy = 0; return; }
        Vec3 to = pos.subtract(owner.getEyePosition());
        double distance = to.length();
        if (distance <= LANDING_RADIUS) {
            dashBy = 0;
            jumpUntil = now + VantageState.JUMP_WINDOW_TICKS;
            // Echo is a one-use relocation marker in this mod. Give the
            // optional double-jump window time to finish, then send Echo
            // back to its owner automatically.
            autoRecallAt = now + VantageState.JUMP_WINDOW_TICKS;
            jumpAirborne = airborne = !owner.onGround();
            launchTick = now;
            landingUntil = now + 200;
            // Release into a short arc rather than stopping the player mid-flight. The second impulse is manual.
            Vec3 carry = owner.getDeltaMovement().horizontal().scale(.54);
            moveOwner(carry.add(0, .32, 0));
            VantageWhistle.arrive(owner);
            return;
        }
        Vec3 wish = to.scale(Math.min(SPEED, distance) / distance);
        Vec3 actual = moveOwner(wish);
        if (actual.dot(wish) < wish.lengthSqr() * .35) { dashBy = 0; return; }
        VantageEffects.thrust(owner, false);
    }

    private boolean landedSinceArrival(long now) {
        // A level approach can start on the ground; allow the arrival impulse to reach the client first.
        return owner.onGround() && (jumpAirborne || now - (jumpUntil - VantageState.JUMP_WINDOW_TICKS) > 6);
    }

    private Vec3 moveOwner(Vec3 wish) {
        var box = owner.getBoundingBox();
        Vec3 step = MaggieField.loaded(level, owner.position().add(wish))
                ? Entity.collideBoundingBox(owner, wish, box, level, List.of()) : Vec3.ZERO;
        if (!level.noBorderCollision(owner, box.move(step))) step = Vec3.ZERO;
        owner.setDeltaMovement(step);
        owner.resetFallDistance();
        owner.needsSync = true;
        owner.connection.send(new ClientboundSetEntityMotionPacket(owner));
        return step;
    }

    private boolean visible(Vec3 to) { return MaggieField.trace(level, owner.getEyePosition(), to).getType() == HitResult.Type.MISS; }
    private static AABB batBox(Vec3 at) { return AABB.ofSize(at, .44, .34, .44); }
    private boolean free(Vec3 at) { return MaggieField.loaded(level, at) && level.noBlockCollision(null, batBox(at)); }
    private Vec3 collideBat(Vec3 wish) {
        if (!MaggieField.loaded(level, pos.add(wish))) return Vec3.ZERO;
        return Entity.collideBoundingBox(CollisionContext.empty(), wish, batBox(pos), level, List.of());
    }
    private static Quaternionf rotation(Vec3 dir) {
        return new Quaternionf().rotationY((float)Math.atan2(dir.x, dir.z))
                .rotateX((float)(-.58 * Math.asin(Math.clamp(dir.y, -1, 1))));
    }
    private void mode(int next) {
        if (mode == next || model == null) return;
        var stack = new ItemStack(HeroItems.ECHO);
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(
                List.of((float)next, (float)mode, (float)Math.floorMod(level.getGameTime(), 24000)), List.of(), List.of(), List.of()));
        ((FieldItemAccess)model).apexduet$stack(stack);
        mode = next;
    }
    void close() {
        if (model != null && !model.isRemoved()) model.discard();
        model = null;
        mode = HOVER;
        launchBy = dashBy = jumpUntil = autoRecallAt = 0;
    }
}
