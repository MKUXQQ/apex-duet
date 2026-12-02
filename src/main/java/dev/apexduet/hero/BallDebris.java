package dev.apexduet.hero;

import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;

final class BallDebris {
    private final Display.ItemDisplay model;
    private final Quaternionf orientation, spin;
    private final int lifetime;
    private final double radius;
    private Vec3 position, velocity;
    private int age;
    private boolean resting;

    private BallDebris(Display.ItemDisplay model, Vec3 position, Vec3 velocity, Quaternionf orientation,
                       Quaternionf spin, double radius, int lifetime) {
        this.model = model;
        this.position = position;
        this.velocity = velocity;
        this.orientation = orientation;
        this.spin = spin;
        this.radius = radius;
        this.lifetime = lifetime;
    }

    static void scatter(ServerLevel level, MaggieField.Field field, Vec3 center, Vec3 forward, int count) {
        var rng = level.getRandom();
        double phase = Math.atan2(forward.z, forward.x) + rng.nextDouble() * Math.PI;
        for (int i = 0; i < count && field.debris.size() < 72; i++) {
            double angle = phase + (i + (rng.nextDouble() - .5) * .5) * Math.TAU / count;
            var out = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            float size = .55f + rng.nextFloat() * .42f;
            var start = center.add(out.scale(.6 + rng.nextDouble() * .21)).add(0, rng.nextDouble() * .42, 0);
            var velocity = out.scale(.26 + rng.nextDouble() * .33).add(0, .24 + rng.nextDouble() * .40, 0);
            var rotation = new Quaternionf().rotationXYZ(rng.nextFloat() * 6f, (float) angle, rng.nextFloat() * 6f);
            var spin = new Quaternionf().rotationXYZ(.12f + rng.nextFloat() * .29f,
                    (rng.nextFloat() - .5f) * .48f, (rng.nextFloat() - .5f) * .38f);
            var model = FieldModels.effect(level, start, rotation, MaggieVisual.SHARD, level.getGameTime(),
                    i % 2, size);
            if (model != null) field.debris.add(new BallDebris(model, start, velocity, rotation, spin,
                    .19 * size, 29 + rng.nextInt(7)));
        }
    }

    boolean step(ServerLevel level) {
        if (++age >= lifetime || model.isRemoved() || !MaggieField.loaded(level, position)) {
            close();
            return false;
        }
        if (resting) return true;
        var request = velocity.add(0, -.056, 0);
        if (!MaggieField.loaded(level, position.add(request))) { close(); return false; }
        var box = AABB.ofSize(position, radius * 2, radius * 2, radius * 2);
        var delta = Entity.collideBoundingBox(CollisionContext.empty(), request, box, level, List.of());
        position = position.add(delta);
        boolean floor = request.y < 0 && Math.abs(request.y - delta.y) > .00001;
        double vx = (Math.abs(request.x - delta.x) > .00001 ? -.46 : .98) * request.x;
        double vz = (Math.abs(request.z - delta.z) > .00001 ? -.46 : .98) * request.z;
        double vy = Math.abs(request.y - delta.y) > .00001 ? -.30 * request.y : request.y;
        velocity = new Vec3(floor ? vx * .69 : vx, vy, floor ? vz * .69 : vz);
        orientation.mul(spin).normalize();
        FieldModels.pose(model, position, orientation);
        resting = floor && Math.abs(request.y) < .095 && velocity.horizontalDistanceSqr() < .007;
        return true;
    }

    void close() { if (!model.isRemoved()) model.discard(); }
}
