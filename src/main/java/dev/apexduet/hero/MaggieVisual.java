package dev.apexduet.hero;

public final class MaggieVisual {
    public static final int PUCK = 0, JET = 1, MAGMA = 2, BLAST = 3, IMPACT = 4, SHARD = 5;
    public static final float JET_LENGTH = 6f, BIG_JET_LENGTH = JET_LENGTH * 1.5f;
    public static final float JET_RADIUS = 2.25f, BIG_JET_RADIUS = JET_RADIUS * 1.5f;

    // The server and the flame mesh sample the same flared nozzle, barrel and tapered tip.
    public static float jetRadius(float distance, float length, float radius) {
        if (length <= 0) return 0;
        float u = Math.clamp(distance / length, 0f, 1f);
        float open = smooth(distance / 1.65f);
        float taper = smooth((u - .74f) / .26f);
        return radius * (.17f + .83f * open) * (1f - .68f * taper);
    }

    private static float smooth(float x) {
        x = Math.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    private MaggieVisual() {}
}
