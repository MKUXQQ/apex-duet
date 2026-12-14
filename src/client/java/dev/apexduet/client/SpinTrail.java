package dev.apexduet.client;

import org.joml.Vector3f;

/** Two points on the rotating model, in camera space before the player mirror. */
final class SpinTrail {
    interface Blade { Motion.Pose at(float seconds); }

    // Keep interpolation error below a tenth of a reference pixel at the
    // near-plane turns while still reusing the same immutable loop table.
    private static final int SUBSTEPS = 512;
    private final int frames;
    private final Vector3f[] outer, inner;

    SpinTrail(float duration, Blade blade, float x0, float y0, float x1, float y1) {
        frames = Math.round(duration * 30);
        int count = frames * SUBSTEPS;
        outer = new Vector3f[count + 1];
        inner = new Vector3f[count + 1];
        for (int i = 0; i < count; i++) {
            var b = blade.at(i / (30f * SUBSTEPS));
            var q = b.rotation();
            outer[i] = q.transform(new Vector3f(x0, y0, 0)).add(b.x(), b.y(), b.z());
            inner[i] = q.transform(new Vector3f(x1, y1, 0)).add(b.x(), b.y(), b.z());
        }
        outer[count] = outer[0];
        inner[count] = inner[0];
    }

    boolean contains(float frame) {
        float phase = frame % frames;
        if (phase < 0) phase += frames;
        float position = phase * SUBSTEPS;
        // The recorded loop is not guaranteed to close smoothly at its seam.
        // Keep both seam-adjacent sub-samples live instead of interpolating
        // through the wrist's restart into the first cached segment.
        return position >= 1 && position < frames * SUBSTEPS - 1;
    }

    // Only interpolate past points of a settled loop. Never hand out a mutable cache entry.
    void sample(float frame, Vector3f a, Vector3f b) {
        if (!contains(frame)) throw new IllegalArgumentException("frame crosses spin seam");
        float cycle = frame % frames;
        if (cycle < 0) cycle += frames;
        float phase = cycle * SUBSTEPS;
        int i = (int) phase;
        a.set(outer[i]).lerp(outer[i + 1], phase - i);
        b.set(inner[i]).lerp(inner[i + 1], phase - i);
    }
}
