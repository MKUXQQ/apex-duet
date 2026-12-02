package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/** The 45 Hz Apex deploy clip shares the placed pad's vertex positions, UVs, and material. */
final class OctanePadDeployment {
    private static final Identifier TEXTURE = Duet.id("textures/item/octane_launch_pad.png");
    private static final OctanePadDeployment CLIP = new OctanePadDeployment();
    private final float[] base;
    private final boolean[] emissive;
    private final int[] trackOffsets;
    private final short[] deltas;
    private final int frameCount, frameStride;
    private final float framesPerTick, deltaScale;

    private static DataInputStream stream(String name) {
        var resource = OctanePadDeployment.class.getResourceAsStream("/assets/apexduet/geometry/" + name + ".bin");
        return new DataInputStream(new BufferedInputStream(Objects.requireNonNull(resource, name)));
    }

    private OctanePadDeployment() {
        try (var clip = stream("octane_pad_deploy"); var mesh = stream("octane_launch_pad")) {
            if (clip.readInt() != 0x4F504431 || mesh.readInt() != 0x44554554)
                throw new IOException("Invalid Octane pad resource");
            frameCount = clip.readInt();
            int trackCount = clip.readInt();
            int triangles = clip.readInt();
            framesPerTick = clip.readFloat() / 20f;
            deltaScale = clip.readFloat();
            if (triangles * 4 != mesh.readInt() || frameCount < 2)
                throw new IOException("Deployment topology disagrees with Octane pad");

            trackOffsets = new int[triangles * 3];
            base = new float[trackOffsets.length * 5];
            emissive = new boolean[trackOffsets.length];
            for (int i = 0; i < trackOffsets.length; i++) {
                int track = clip.readUnsignedShort();
                if (track >= trackCount) throw new IOException("Invalid Octane pad track");
                trackOffsets[i] = track * 3;
                for (int component = 0; component < 5; component++) base[i * 5 + component] = mesh.readFloat();
                mesh.skipNBytes(12); // The animated face normal is recomputed from its three morphed positions.
                emissive[i] = mesh.readUnsignedByte() != 0;
                if (i % 3 == 2) mesh.skipNBytes(33); // DUET stores triangles as (A, B, C, C).
            }
            frameStride = trackCount * 3;
            deltas = new short[frameCount * frameStride];
            for (int i = 0; i < deltas.length; i++) deltas[i] = clip.readShort();
            if (clip.read() != -1 || mesh.read() != -1) throw new IOException("Mismatched Octane pad data length");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    static boolean submit(float ageTicks, PoseStack poses, SubmitNodeCollector collector, int light, int overlay) {
        float frame = ageTicks * CLIP.framesPerTick;
        if (!(frame >= 0 && frame < CLIP.frameCount - 1)) return false;
        CLIP.draw(frame, poses, collector, light, overlay);
        return true;
    }

    private void draw(float frame, PoseStack poses, SubmitNodeCollector collector, int light, int overlay) {
        int frameOffset = (int)frame * frameStride;
        float fraction = frame - (int)frame;
        collector.submitCustomGeometry(poses, RenderTypes.entityCutout(TEXTURE), (pose, consumer) -> {
            var matrix = pose.pose();
            boolean reflected = matrix.determinant3x3() < 0;
            var face = new float[9];
            var normal = new Vector3f();
            for (int tri = 0; tri < trackOffsets.length; tri += 3) {
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = tri + corner;
                    int track = frameOffset + trackOffsets[vertex];
                    for (int axis = 0; axis < 3; axis++) {
                        int a = deltas[track + axis], b = deltas[track + frameStride + axis];
                        face[corner * 3 + axis] = base[vertex * 5 + axis] + (a + (b - a) * fraction) * deltaScale;
                    }
                }
                float abX = face[3]-face[0], abY = face[4]-face[1], abZ = face[5]-face[2];
                float acX = face[6]-face[0], acY = face[7]-face[1], acZ = face[8]-face[2];
                normal.set(abY*acZ-abZ*acY, abZ*acX-abX*acZ, abX*acY-abY*acX);
                if (normal.lengthSquared() < 1e-18f) continue;
                normal.normalize();
                pose.transformNormal(normal.x,normal.y,normal.z,normal);
                for (int index = 0; index < 4; index++) {
                    int corner = Math.min(reflected ? 3 - index : index, 2);
                    int vertex = tri + corner;
                    float x = face[corner * 3], y = face[corner * 3 + 1], z = face[corner * 3 + 2];
                    consumer.addVertex(matrix.m00()*x+matrix.m10()*y+matrix.m20()*z+matrix.m30(),
                            matrix.m01()*x+matrix.m11()*y+matrix.m21()*z+matrix.m31(),
                            matrix.m02()*x+matrix.m12()*y+matrix.m22()*z+matrix.m32(), -1,
                            base[vertex*5+3], base[vertex*5+4], overlay, emissive[vertex] ? 0xf000f0 : light,
                            normal.x, normal.y, normal.z);
                }
            }
        });
    }
}
