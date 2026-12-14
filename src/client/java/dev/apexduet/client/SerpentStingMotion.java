package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;
import org.joml.Matrix4f;

/** Original HookSword tracks; action IDs remain shared with input and audio. */
public final class SerpentStingMotion {
    public enum Clip { IDLE, DRAW, INSPECT, SPIN, ATTACK, SHEATHE }
    public record Sample(Pose hand, Pose knife, Pose support, float energy) {}

    public static int inspectCount() { return 4; }

    public static float duration(Clip clip, int variant) {
        return SerpentStingNative.duration(clip, variant);
    }

    public static Sample sample(Clip clip, int variant, float time,
                                float movement, float crouch, float sprint) {
        return SerpentStingNative.sample(clip, variant, time, movement, crouch, sprint);
    }

    public static Matrix4f[] skin(Clip clip, int variant, float time, float crouch, float sprint) {
        return SerpentStingNative.skin(clip, variant, time, crouch, sprint);
    }

    private SerpentStingMotion() {}
}