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

final class RaptorClawMotion {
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

    record Sample(Bone handle, Bone pivot, Bone blade, Hand right, Hand left) {
        Sample mix(Sample other, float weight) {
            return new Sample(handle.mix(other.handle, weight), pivot.mix(other.pivot, weight),
                    blade.mix(other.blade, weight), right.mix(other.right, weight), left.mix(other.left, weight));
        }
    }

    private record Frame(int lower, int upper, float fraction) {}
    record Clip(String name, float fps, boolean loop, float[][] keys, float[][] holo, float[][] smear) {
        float duration() { return (keys.length - 1) / fps; }

        private Frame frame(float seconds) {
            float frame = Math.max(0, seconds) * fps;
            if (loop && keys.length > 1) frame %= keys.length - 1;
            else frame = Math.min(keys.length - 1, frame);
            int lower = (int)frame;
            return new Frame(lower, Math.min(lower + 1, keys.length - 1), frame - lower);
        }

        Sample sample(float seconds) {
            Frame frame = frame(seconds);
            Sample first = read(keys[frame.lower]);
            return frame.fraction <= 0 ? first : first.mix(read(keys[frame.upper]), frame.fraction);
        }

        Bone[] hologram(float seconds) {
            if (holo == null) return null;
            Frame frame = frame(seconds);
            Bone[] parts = new Bone[holo[0].length / 12];
            for (int i = 0; i < parts.length; i++) {
                int offset = i * 12;
                parts[i] = bone(holo[frame.lower], offset).mix(bone(holo[frame.upper], offset), frame.fraction);
            }
            return parts;
        }

        float[] smear(float seconds) {
            if (smear == null) return null;
            Frame frame = frame(seconds);
            float[] a = smear[frame.lower], b = smear[frame.upper];
            if (a[0] + (b[0]-a[0])*frame.fraction < .012f) return null;
            float[] row = new float[a.length];
            for (int i = 0; i < row.length; i++) row[i] = a[i] + (b[i]-a[i])*frame.fraction;
            return row;
        }
    }

    private record Library(Map<String, Clip> clips, int hologramParts) {}
    private static final Library LIBRARY = load();

    static Clip clip(String name) {
        Clip clip = LIBRARY.clips.get(name);
        if (clip == null) throw new IllegalArgumentException("Unknown Raptor's Claw clip: " + name);
        return clip;
    }

    static int hologramParts() { return LIBRARY.hologramParts; }

    private static Sample read(float[] values) {
        return new Sample(bone(values, 0), bone(values, 12), bone(values, 24),
                hand(values, 36), hand(values, 51));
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
        return new Hand(point(data,i), point(data,i+3), point(data,i+6),
                point(data,i+9), point(data,i+12));
    }

    private static Vector3f point(float[] values, int i) {
        return new Vector3f(values[i], values[i+1], values[i+2]);
    }

    private static Library load() {
        try (var stream = RaptorClawMotion.class.getResourceAsStream(
                "/assets/apexduet/animations/raptor_claw.bin")) {
            if (stream == null) throw new IOException("Missing Raptor's Claw motion library");
            var in = new DataInputStream(new BufferedInputStream(stream));
            if (in.readInt() != 0x52504332) throw new IOException("Invalid Raptor's Claw motion header");
            int count = in.readInt(), parts = in.readInt(), smearVertices = in.readInt();
            if (count < 1 || count > 128 || parts < 1 || parts > 32) throw new IOException("Invalid motion counts");
            if (smearVertices < 1 || smearVertices > 256) throw new IOException("Invalid smear vertex count");
            Map<String, Clip> clips = new HashMap<>();
            for (int i = 0; i < count; i++) {
                String name = in.readUTF();
                int frames = in.readInt();
                float fps = in.readFloat();
                boolean loop = in.readBoolean(), hologram = in.readBoolean(), smear = in.readBoolean();
                if (frames < 1 || frames > 1500 || !Float.isFinite(fps) || fps <= 0)
                    throw new IOException("Invalid Raptor's Claw track: " + name);
                Clip clip = new Clip(name, fps, loop, keys(in, frames, 66),
                        hologram ? keys(in, frames, parts * 12) : null,
                        smear ? keys(in, frames, 1 + smearVertices * 3) : null);
                if (clips.put(name, clip) != null) throw new IOException("Duplicate track " + name);
            }
            if (in.read() != -1) throw new IOException("Unexpected Raptor's Claw motion data");
            return new Library(Map.copyOf(clips), parts);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static float[][] keys(DataInputStream in, int frames, int channels) throws IOException {
        float[][] keys = new float[frames][channels];
        for (var row : keys)
            for (int i = 0; i < row.length; i++) {
                row[i] = in.readFloat();
                if (!Float.isFinite(row[i])) throw new IOException("Nonfinite Raptor's Claw key");
            }
        return keys;
    }

    private RaptorClawMotion() {}
}
