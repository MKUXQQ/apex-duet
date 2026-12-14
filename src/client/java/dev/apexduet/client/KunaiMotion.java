package dev.apexduet.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Camera-relative native KNU2 tracks; no state or retiming in the sampler. */
final class KunaiMotion {
    record Bone(Vector3f position, Quaternionf rotation, Vector3f scale) {
        Bone mix(Bone other, float weight) {
            return new Bone(new Vector3f(position).lerp(other.position, weight),
                    new Quaternionf(rotation).slerp(other.rotation, weight),
                    new Vector3f(scale).lerp(other.scale, weight));
        }
    }

    record Hand(Vector3f joint, Vector3f tip, Vector3f wrist, Vector3f elbow, Vector3f littleFinger) {
        Hand mix(Hand other, float weight) {
            return new Hand(new Vector3f(joint).lerp(other.joint, weight),
                    new Vector3f(tip).lerp(other.tip, weight),
                    new Vector3f(wrist).lerp(other.wrist, weight),
                    new Vector3f(elbow).lerp(other.elbow, weight),
                    new Vector3f(littleFinger).lerp(other.littleFinger, weight));
        }
    }

    record Sample(Bone weapon, Bone knife, Hand right, Hand left) {
        Sample mix(Sample other, float weight) {
            return new Sample(weapon.mix(other.weapon, weight), knife.mix(other.knife, weight),
                    right.mix(other.right, weight), left.mix(other.left, weight));
        }
    }

    static final class Clip {
        private final String name;
        private final float fps;
        private final boolean loop;
        private final float[][] keys;
        private final Clip[] legs;

        private Clip(String name, float fps, boolean loop, float[][] keys) {
            this.name = name;
            this.fps = fps;
            this.loop = loop;
            this.keys = keys;
            this.legs = null;
        }

        private Clip(String name, Clip first, Clip second) {
            this.name = name;
            this.fps = 0;
            this.loop = true;
            this.keys = null;
            this.legs = new Clip[]{first, second};
        }

        String name() { return name; }
        boolean loop() { return loop; }
        float duration() {
            return legs == null ? (keys.length - 1) / fps : legs[0].duration() + legs[1].duration();
        }

        Sample sample(float seconds) {
            float time = Math.max(0, seconds);
            Sample pose;
            if (legs != null) {
                time %= duration();
                pose = time < legs[0].duration() ? legs[0].nativeSample(time)
                        : legs[1].nativeSample(time - legs[0].duration());
            } else {
                if (loop && keys.length > 1) time %= duration();
                pose = nativeSample(time);
            }
            if (!name.equals("drawsprint_voidwalker")) return pose;
            float rise = .035f * Math.min(smooth(time / .12f), smooth((duration() - time) / .12f));
            return rise > 0 ? translateY(pose, rise) : pose;
        }

        private Sample nativeSample(float seconds) {
            float frame = Math.min(keys.length - 1, Math.max(0, seconds) * fps);
            int lower = (int)frame;
            float fraction = frame - lower;
            Sample first = read(keys[lower]);
            return fraction == 0 ? first : first.mix(read(keys[lower + 1]), fraction);
        }
    }

    private static final Map<String, Clip> CLIPS = load();

    static Clip clip(String name) {
        Clip clip = CLIPS.get("inspect".equals(name) ? "inspect_generic" : name);
        if (clip == null) throw new IllegalArgumentException("Unknown classic Kunai clip: " + name);
        return clip;
    }

    private static Sample read(float[] values) {
        return new Sample(bone(values, 0), bone(values, 12), hand(values, 24), hand(values, 39));
    }

    private static Sample translateY(Sample sample, float amount) {
        return new Sample(translateY(sample.weapon(), amount), translateY(sample.knife(), amount),
                translateY(sample.right(), amount), translateY(sample.left(), amount));
    }

    private static Bone translateY(Bone bone, float amount) {
        return new Bone(new Vector3f(bone.position()).add(0, amount, 0),
                new Quaternionf(bone.rotation()), new Vector3f(bone.scale()));
    }

    private static Hand translateY(Hand hand, float amount) {
        return new Hand(raise(hand.joint(), amount), raise(hand.tip(), amount), raise(hand.wrist(), amount),
                raise(hand.elbow(), amount), raise(hand.littleFinger(), amount));
    }

    private static Vector3f raise(Vector3f point, float amount) {
        return new Vector3f(point).add(0, amount, 0);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static Bone bone(float[] data, int i) {
        var axes = new Matrix3f(
                data[i], data[i+4], data[i+8], data[i+1], data[i+5], data[i+9],
                data[i+2], data[i+6], data[i+10]);
        var scale = new Vector3f(axes.getColumn(0, new Vector3f()).length(),
                axes.getColumn(1, new Vector3f()).length(), axes.getColumn(2, new Vector3f()).length());
        var rotation = new Quaternionf().setFromUnnormalized(axes).normalize();
        return new Bone(new Vector3f(data[i+3], data[i+7], data[i+11]), rotation, scale);
    }

    private static Hand hand(float[] data, int i) {
        return new Hand(point(data, i), point(data, i+3), point(data, i+6),
                point(data, i+9), point(data, i+12));
    }

    private static Vector3f point(float[] values, int i) {
        return new Vector3f(values[i], values[i+1], values[i+2]);
    }

    private static Map<String, Clip> load() {
        try (var stream = KunaiMotion.class.getResourceAsStream("/assets/apexduet/animations/kunai_motion.bin")) {
            if (stream == null) throw new IOException("Missing classic Kunai motion library");
            var in = new DataInputStream(new BufferedInputStream(stream));
            if (in.readInt() != 0x4b4e5532) throw new IOException("Invalid Kunai motion header");
            int count = in.readInt();
            if (count < 1 || count > 128) throw new IOException("Invalid Kunai motion count");
            Map<String, Clip> clips = new HashMap<>();
            for (int i = 0; i < count; i++) {
                String name = in.readUTF();
                int frames = in.readInt();
                float fps = in.readFloat();
                boolean loop = in.readBoolean();
                int channels = in.readInt();
                if (frames < 1 || frames > 2000 || !Float.isFinite(fps) || fps <= 0 || channels != 54)
                    throw new IOException("Invalid Kunai track: " + name);
                float[][] keys = new float[frames][channels];
                for (var row : keys)
                    for (int j = 0; j < channels; j++) {
                        row[j] = in.readFloat();
                        if (!Float.isFinite(row[j])) throw new IOException("Nonfinite Kunai key: " + name);
                    }
                if (clips.put(name, new Clip(name, fps, loop, keys)) != null)
                    throw new IOException("Duplicate Kunai track: " + name);
            }
            if (in.read() != -1) throw new IOException("Unexpected Kunai motion data");
            // Both native leg junctions coincide; retain their full original clocks.
            clips.put("kunai_spin", new Clip("kunai_spin",
                    required(clips, "regrip_to_crouch"), required(clips, "regrip_to_idle")));
            return Map.copyOf(clips);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Clip required(Map<String, Clip> clips, String name) throws IOException {
        Clip clip = clips.get(name);
        if (clip == null) throw new IOException("Missing native Kunai track: " + name);
        return clip;
    }

    private KunaiMotion() {}
}
