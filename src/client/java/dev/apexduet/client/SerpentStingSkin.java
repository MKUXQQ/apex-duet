package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Original first-person Hooksword mesh deformed by its five original joints. */
public final class SerpentStingSkin {
    private static final String[] JOINTS = {
            "def_c_base", "def_c_sword", "def_c_brace", "def_c_blade", "def_c_arm_lock"};
    private static final Data DATA = load();
    private static final ArrayDeque<Frame> FREE = new ArrayDeque<>();

    /** Joint deltas already use the saved mesh's local coordinates; no extra model transform is applied. */
    public static void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                              Matrix4f[] joints) {
        if (joints == null || joints.length != JOINTS.length)
            throw new IllegalArgumentException("Serpent skin requires base/sword/brace/blade/arm-lock joints");
        Frame frame;
        synchronized (FREE) { frame = FREE.pollFirst(); }
        if (frame == null) frame = new Frame();
        frame.snapshot(joints, light, overlay);
        Frame captured = frame;
        collector.submitCustomGeometry(poses, SerpentStingMaterial.base(), (pose, out) -> {
            try { captured.emit(pose, out); } finally { captured.finish(); }
        });
        collector.order(1).submitCustomGeometry(poses, SerpentStingMaterial.glow(), (pose, out) -> {
            try { captured.emit(pose, out); } finally { captured.finish(); }
        });
    }

    private record Data(float[] rest, byte[] bones, float[] weights, char[] indices) {}

    private static Data load() {
        try (var in = new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SerpentStingSkin.class.getResourceAsStream("/assets/apexduet/geometry/serpent_sting_skin.bin"),
                "serpent_sting_skin.bin")))) {
            if (in.readInt() != 0x53534B4E || in.readInt() != 2 || in.readInt() != JOINTS.length)
                throw new IOException("Serpent skin header");
            int vertices = in.readInt(), count = in.readInt();
            if (vertices <= 0 || vertices > 65536 || count <= 0 || count > 1_000_000 || (count & 3) != 0)
                throw new IOException("Serpent skin counts");
            for (String name : JOINTS)
                if (!name.equals(in.readUTF())) throw new IOException("Serpent skin joint order");
            float[] rest = new float[vertices * 8], weights = new float[vertices * 4];
            byte[] bones = new byte[vertices * 4];
            for (int vertex = 0; vertex < vertices; vertex++) {
                int r = vertex * 8, w = vertex * 4;
                for (int channel = 0; channel < 8; channel++) {
                    float value = in.readFloat();
                    if (!Float.isFinite(value)) throw new IOException("Serpent skin nonfinite vertex");
                    rest[r + channel] = value;
                }
                float nx = rest[r + 5], ny = rest[r + 6], nz = rest[r + 7];
                if (Math.abs(nx * nx + ny * ny + nz * nz - 1) > 1e-4f)
                    throw new IOException("Serpent skin normal length");
                for (int slot = 0; slot < 4; slot++) {
                    int bone = in.readUnsignedByte();
                    if (bone >= JOINTS.length) throw new IOException("Serpent skin bone index");
                    bones[w + slot] = (byte) bone;
                }
                float sum = 0;
                for (int slot = 0; slot < 4; slot++) {
                    float weight = in.readFloat();
                    if (!Float.isFinite(weight) || weight < 0 || weight > 1)
                        throw new IOException("Serpent skin bone weight");
                    weights[w + slot] = weight;
                    sum += weight;
                }
                if (Math.abs(sum - 1) > 1e-5f) throw new IOException("Serpent skin weight sum");
            }
            char[] indices = new char[count];
            for (int i = 0; i < count; i++) {
                int vertex = in.readUnsignedShort();
                if (vertex >= vertices) throw new IOException("Serpent skin vertex index");
                indices[i] = (char) vertex;
                if ((i & 3) == 3 && indices[i] != indices[i - 1])
                    throw new IOException("Serpent skin triangle duplicate");
            }
            if (in.read() != -1) throw new IOException("Serpent skin trailing data");
            return new Data(rest, bones, weights, indices);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    // A deferred callback owns this independent joint/light snapshot until it has emitted.
    private static final class Frame {
        private final float[] affine = new float[JOINTS.length * 12];
        private final float[] normals = new float[JOINTS.length * 9];
        private final float[] skinned = new float[DATA.rest.length / 8 * 6];
        private int pending;
        private boolean prepared;

        void snapshot(Matrix4f[] joints, int light, int overlay) {
            pending = 2;
            prepared = false;
            for (int joint = 0; joint < JOINTS.length; joint++) {
                Matrix4f m = Objects.requireNonNull(joints[joint], JOINTS[joint]);
                if (!Float.isFinite(m.m03()) || !Float.isFinite(m.m13())
                        || !Float.isFinite(m.m23()) || !Float.isFinite(m.m33())
                        || Math.abs(m.m03()) > 1e-5f || Math.abs(m.m13()) > 1e-5f
                        || Math.abs(m.m23()) > 1e-5f || Math.abs(m.m33() - 1) > 1e-5f)
                    throw new IllegalArgumentException("Serpent joint must be finite and affine");
                int k = joint * 12, n = joint * 9;
                float a = m.m00(), b = m.m10(), c = m.m20();
                float d = m.m01(), e = m.m11(), f = m.m21();
                float g = m.m02(), h = m.m12(), i = m.m22();
                affine[k] = a; affine[k + 1] = b; affine[k + 2] = c; affine[k + 3] = m.m30();
                affine[k + 4] = d; affine[k + 5] = e; affine[k + 6] = f; affine[k + 7] = m.m31();
                affine[k + 8] = g; affine[k + 9] = h; affine[k + 10] = i; affine[k + 11] = m.m32();
                float det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
                if (Math.abs(det) > 1e-10f) {
                    float inverse = 1 / det;
                    normals[n] = (e * i - f * h) * inverse;
                    normals[n + 1] = (f * g - d * i) * inverse;
                    normals[n + 2] = (d * h - e * g) * inverse;
                    normals[n + 3] = (c * h - b * i) * inverse;
                    normals[n + 4] = (a * i - c * g) * inverse;
                    normals[n + 5] = (b * g - a * h) * inverse;
                    normals[n + 6] = (b * f - c * e) * inverse;
                    normals[n + 7] = (c * d - a * f) * inverse;
                    normals[n + 8] = (a * e - b * d) * inverse;
                } else {
                    // A native zero-scale hide key has no inverse normal matrix.
                    normals[n] = a; normals[n + 1] = b; normals[n + 2] = c;
                    normals[n + 3] = d; normals[n + 4] = e; normals[n + 5] = f;
                    normals[n + 6] = g; normals[n + 7] = h; normals[n + 8] = i;
                }
            }
            for (float value : affine)
                if (!Float.isFinite(value)) throw new IllegalArgumentException("Nonfinite Serpent joint");
            for (float value : normals)
                if (!Float.isFinite(value)) throw new IllegalArgumentException("Nonfinite Serpent normal matrix");
        }

        private synchronized void prepare() {
            if (prepared) return;
            for (int vertex = 0; vertex < DATA.rest.length / 8; vertex++) {
                int r = vertex * 8, set = vertex * 4, dst = vertex * 6;
                float x = DATA.rest[r], y = DATA.rest[r + 1], z = DATA.rest[r + 2];
                float nx = DATA.rest[r + 5], ny = DATA.rest[r + 6], nz = DATA.rest[r + 7];
                float px = 0, py = 0, pz = 0, ox = 0, oy = 0, oz = 0;
                for (int slot = 0; slot < 4; slot++) {
                    float weight = DATA.weights[set + slot];
                    if (weight == 0) continue;
                    int joint = DATA.bones[set + slot] & 255, k = joint * 12, n = joint * 9;
                    px += weight * (affine[k] * x + affine[k + 1] * y + affine[k + 2] * z + affine[k + 3]);
                    py += weight * (affine[k + 4] * x + affine[k + 5] * y + affine[k + 6] * z + affine[k + 7]);
                    pz += weight * (affine[k + 8] * x + affine[k + 9] * y + affine[k + 10] * z + affine[k + 11]);
                    ox += weight * (normals[n] * nx + normals[n + 1] * ny + normals[n + 2] * nz);
                    oy += weight * (normals[n + 3] * nx + normals[n + 4] * ny + normals[n + 5] * nz);
                    oz += weight * (normals[n + 6] * nx + normals[n + 7] * ny + normals[n + 8] * nz);
                }
                float length = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
                if (length > 1e-10f) { ox /= length; oy /= length; oz /= length; }
                else { ox = nx; oy = ny; oz = nz; }
                skinned[dst] = px; skinned[dst + 1] = py; skinned[dst + 2] = pz;
                skinned[dst + 3] = ox; skinned[dst + 4] = oy; skinned[dst + 5] = oz;
            }
            prepared = true;
        }

        void emit(PoseStack.Pose pose, VertexConsumer out) {
            prepare();
            boolean reflected = pose.pose().determinant3x3() < 0;
            Vector3f normal = new Vector3f();
            for (int n = 0; n < DATA.indices.length; n++) {
                int index = reflected ? (n & ~3) + (3 - (n & 3)) : n;
                int vertex = DATA.indices[index], s = vertex * 6, r = vertex * 8;
                float x = skinned[s], y = skinned[s + 1], z = skinned[s + 2];
                pose.transformNormal(skinned[s + 3], skinned[s + 4], skinned[s + 5], normal);
                out.addVertex(pose, x, y, z).setUv(DATA.rest[r + 3], DATA.rest[r + 4])
                        .setColor(Math.round((normal.x * .5f + .5f) * 255),
                                Math.round((normal.y * .5f + .5f) * 255),
                                Math.round((normal.z * .5f + .5f) * 255), 255);
            }
        }

        synchronized void finish() {
            if (--pending == 0) synchronized (FREE) { if (FREE.size() < 2) FREE.addFirst(this); }
        }
    }

    private SerpentStingSkin() {}
}
