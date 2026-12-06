package dev.apexduet.client;

import org.joml.Vector3f;

/** Shared blade coordinates used by the texture-mapped fox-blade effect. */
final class FoxBladeVfx {
    interface Sink {
        void vertex(float x, float y, float z, int rgb, float alpha, float u, float v);
    }

    interface Wrist { Motion.Pose at(float time); }

    static Vector3f position(Motion.Pose pose, float x, float y, float z) {
        return new Vector3f(x, y, z).mul(FoxBladeMotion.SCALE).rotate(pose.rotation())
                .add(pose.x(), pose.y(), pose.z());
    }

    static float edgeY(float u) {
        float t = Math.clamp(u, 0f, 1f);
        t = t * t * (3f - 2f * t);
        return -.030f + .084f * t + .012f * (float) Math.sin(u * 13f);
    }

    static float cap(float value) { return Math.clamp(value, 0f, 1f); }

    private FoxBladeVfx() {}
}
