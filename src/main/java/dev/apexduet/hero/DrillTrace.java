package dev.apexduet.hero;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class DrillTrace {
    private static final double EPS = MaggieField.EPS;
    private static final double AIR_IGNITION = 1.25;

    record Target(Vec3 point, double distance, boolean wall) {}

    static Target pick(Player player, Vec3 eye, Vec3 direction) {
        Level level = player.level();
        Vec3 end = eye.add(direction.scale(MaggieField.DRILL_RANGE));
        var block = MaggieField.trace(level, eye, end);
        boolean wall = block.getType() != HitResult.Type.MISS;
        if (wall) end = block.getLocation();
        double best = eye.distanceToSqr(end);
        Vec3 entry = null;
        for (var entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(.02),
                e -> e != player && e.isAlive() && !e.isSpectator() && !e.isPassengerOfSameVehicle(player))) {
            var box = entity.getBoundingBox();
            Vec3 point = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
            if (point == null) continue;
            double d = eye.distanceToSqr(point);
            if (d < best) { best = d; entry = point; }
        }
        if (entry != null || !wall) {
            double launch = entry == null ? AIR_IGNITION : Math.max(.04, Math.sqrt(best) - .18);
            return new Target(eye.add(direction.scale(launch)), launch, false);
        }
        return new Target(end, Math.sqrt(best), true);
    }

    // Intersect the ray with occupied collision boxes; step to their farthest contiguous exit,
    // not to the next voxel or hit-face normal. This also handles stairs, fences and trapdoors.
    static double depth(Level level, Vec3 face, Vec3 direction) {
        double distance = 0;
        for (int i = 0; i < 96; i++) {
            Vec3 point = face.add(direction.scale(distance + EPS));
            if (!MaggieField.loaded(level, point)) return -1;
            var neighborhood = AABB.ofSize(point, EPS * .5, EPS * .5, EPS * .5);
            double advance = 0;
            for (var shape : level.getBlockCollisions(null, neighborhood)) {
                for (var box : shape.toAabbs()) {
                    if (!box.contains(point)) continue;
                    advance = Math.max(advance, Math.min(exit(point.x, direction.x, box.minX, box.maxX),
                            Math.min(exit(point.y, direction.y, box.minY, box.maxY),
                                    exit(point.z, direction.z, box.minZ, box.maxZ))));
                }
            }
            if (advance <= 0) return distance;
            distance += EPS + advance;
            if (distance > MaggieField.MAX_WALL + EPS * .25) return -1;
        }
        return -1;
    }

    private static double exit(double origin, double dir, double min, double max) {
        if (Math.abs(dir) < 1e-12) return Double.POSITIVE_INFINITY;
        return ((dir > 0 ? max : min) - origin) / dir;
    }

    static boolean burns(Level level, AABB box, Vec3 nozzle, Vec3 dir, float length, float radius) {
        double middle = box.getCenter().subtract(nozzle).dot(dir);
        double half = .5 * (Math.abs(dir.x) * box.getXsize() + Math.abs(dir.y) * box.getYsize()
                + Math.abs(dir.z) * box.getZsize());
        double low = Math.max(EPS, middle - half), high = Math.min(length - EPS, middle + half);
        if (low > high) return false;
        if (crosses(level, box, nozzle, dir, Math.clamp(middle, low, high), length, radius)) return true;
        int sections = Math.max(1, (int)Math.ceil((high - low) / .20));
        for (int i = 0; i <= sections; i++) {
            if (crosses(level, box, nozzle, dir, low + (high - low) * i / sections, length, radius)) return true;
        }
        return false;
    }

    private static boolean crosses(Level level, AABB box, Vec3 nozzle, Vec3 dir, double along, float length, float radius) {
        Vec3 axis = nozzle.add(dir.scale(along));
        Vec3 point = nearest(box, axis);
        // Use the closest point's actual projection, not its distance to a sphere around this slice.
        // A point behind the nozzle or beyond the tip cannot take damage from a diagonal flame.
        double at = point.subtract(nozzle).dot(dir);
        if (at < 0 || at > length) return false;
        Vec3 center = nozzle.add(dir.scale(at));
        double radial = center.distanceToSqr(point);
        double reach = MaggieVisual.jetRadius((float)at, length, radius);
        return radial <= reach * reach && (radial < EPS * EPS ||
                MaggieField.trace(level, center, point).getType() == HitResult.Type.MISS);
    }

    private static Vec3 nearest(AABB box, Vec3 point) {
        return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY),
                Math.clamp(point.z, box.minZ, box.maxZ));
    }

    private DrillTrace() {}
}
