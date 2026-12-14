package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
import dev.apexduet.client.mixin.RenderTypeInvoker;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Vector3f;

/** Source energy meshes and a short sweep of the actual animated blade edge. */
final class KunaiNativeFx {
    private record Surface(float[] vertices, int[] faces, int[] written, RenderType material) {}
    private static final float INSIGNIA_START = 67 / 30f;
    private static final float INSIGNIA_FINISH = 78 / 30f;
    private static final float INSIGNIA_SCALE = .52f;
    // Authored W centreline in its source Y/Z plane; frames follow the native knife-tip turns.
    private static final float[][] INSIGNIA_STROKES = {
            {-.2916f, .4238f, 67 / 30f}, {-.151f, -.210f, 70 / 30f},
            {-.0402f, .1946f, 72 / 30f}, {.0134f, -.174f, 75 / 30f},
            {.3103f, .3033f, 78 / 30f}
    };
    // First two rows of the source centreline's affine least-squares inverse.
    private static final float[][] INSIGNIA_FIT = {
            {-1.3395591f, -.5494770f, -.0540229f, .2650366f, 1.6780223f},
            {1.0078657f, -.9584904f, .2685646f, -.8710497f, .5531098f}
    };
    private record Stroke(int segment, float along) {}
    private static final RenderType TRAIL = material("kunai_native_smear", false);
    private static final Surface TIP = loadSurface("kunai_native_tip", false);
    private static final Surface[] INSIGNIA = {
            loadSurface("kunai_native_w_energy_dark", true),
            loadSurface("kunai_native_w_energy", false),
            loadSurface("kunai_native_w_energy_glow", false)
    };
    private static float[][] insigniaPositions;

    static void draw(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Sample sample,
                     KunaiMotion.Clip clip, float seconds) {
        trail(poses, out, clip, seconds);
        if (clip.name().equals("inspect_portal") || clip.name().equals("inspect_fly")
                || clip.name().equals("inspect_insignia")) {
            float alpha = envelope(seconds, .30f, clip.duration() - .25f);
            if (alpha > 0) tip(poses, out, sample, alpha, seconds);
        }
        if (clip.name().equals("inspect_insignia")) {
            float end = dev.apexduet.hero.KunaiNetwork.presentationDuration(clip.name());
            float alpha = Math.clamp((end - seconds) / .30f, 0, 1);
            if (seconds >= INSIGNIA_START && alpha > 0) insignia(poses, out, clip, alpha, seconds);
        }
    }

    private static Vector3f edge(KunaiMotion.Clip clip, float seconds, float y) {
        var knife = clip.sample(seconds).knife();
        return new Vector3f(0, y, 0).mul(knife.scale()).rotate(knife.rotation()).add(knife.position());
    }

    private static void trail(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Clip clip, float seconds) {
        // Let the hand's entrance blend settle before using unblended source history.
        if (seconds < .10f) return;
        if (!(clip.name().startsWith("melee_") && !clip.name().equals("melee_doorKick")
                || clip.name().equals("drawfirst") || clip.name().equals("inspect_fly")
                || clip.name().equals("kunai_spin"))) return;
        float start = Math.max(0, seconds - .055f);
        if (seconds - start < .005f) return;
        float distance = edge(clip, seconds, .276f).distance(edge(clip, start, .276f));
        float strength = Math.clamp((distance - .025f) / .075f, 0, .72f);
        if (strength <= .004f) return;
        // The independent source smear rigs have no proven attachment. Sampling
        // def_magazine prevents the streak detaching during tosses and spins.
        int segments = 6;
        float[] positions = new float[(segments + 1) * 6];
        float[] uv = new float[(segments + 1) * 4];
        int[] faces = new int[segments * 6];
        for (int i = 0; i <= segments; i++) {
            float t = i / (float) segments;
            Vector3f root = edge(clip, start + (seconds - start) * t, .10f);
            Vector3f tip = edge(clip, start + (seconds - start) * t, .276f);
            int p = i * 6, u = i * 4;
            positions[p] = root.x; positions[p + 1] = root.y; positions[p + 2] = root.z;
            positions[p + 3] = tip.x; positions[p + 4] = tip.y; positions[p + 5] = tip.z;
            uv[u] = 1 - t; uv[u + 1] = 0; uv[u + 2] = 1 - t; uv[u + 3] = 1;
            if (i < segments) {
                int f = i * 6, a = i * 2;
                faces[f] = a; faces[f + 1] = a + 1; faces[f + 2] = a + 3;
                faces[f + 3] = a; faces[f + 4] = a + 3; faces[f + 5] = a + 2;
            }
        }
        out.order(2).submitCustomGeometry(poses, TRAIL,
                (pose, vertices) -> emit(pose, vertices, positions, uv, faces, null, strength, seconds));
    }

    private static void tip(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Sample sample, float alpha, float seconds) {
        var knife = sample.knife();
        float[] positions = new float[TIP.vertices.length / 5 * 3];
        var point = new Vector3f();
        for (int v = 0; v < positions.length / 3; v++) {
            int s = v * 5, d = v * 3;
            point.set(TIP.vertices[s + 2] * .30f, .27f + TIP.vertices[s] * .30f, TIP.vertices[s + 1] * .30f)
                    .mul(knife.scale()).rotate(knife.rotation()).add(knife.position());
            positions[d] = point.x; positions[d + 1] = point.y; positions[d + 2] = point.z;
        }
        submit(poses, out, TIP, positions, alpha, seconds);
    }

    private static void insignia(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Clip clip, float alpha, float seconds) {
        if (insigniaPositions == null) insigniaPositions = registerInsignia(clip);
        for (int i = 0; i < INSIGNIA.length; i++)
            submit(poses, out, INSIGNIA[i], insigniaPositions[i], alpha, seconds);
    }

    private static float[][] registerInsignia(KunaiMotion.Clip clip) {
        var tips = new Vector3f[INSIGNIA_STROKES.length];
        var alongY = new Vector3f();
        var alongZ = new Vector3f();
        for (int i = 0; i < tips.length; i++) {
            tips[i] = edge(clip, INSIGNIA_STROKES[i][2], .276f);
            alongY.fma(INSIGNIA_FIT[0][i], tips[i]);
            alongZ.fma(INSIGNIA_FIT[1][i], tips[i]);
        }
        var normal = new Vector3f(alongY).cross(alongZ).normalize()
                .mul((float) Math.sqrt(alongY.length() * alongZ.length()));
        var center = new Vector3f();
        for (var tip : tips) center.add(tip);
        center.div(tips.length);
        float[][] registered = new float[INSIGNIA.length][];
        // Source attachment matrices are absent. Retain each mesh's local width/UV,
        // and correct its centreline to the actual five native knife-tip turns.
        for (int i = 0; i < INSIGNIA.length; i++) {
            Surface surface = INSIGNIA[i];
            float[] positions = new float[surface.vertices.length / 5 * 3];
            for (int v = 0; v < positions.length / 3; v++) {
                int s = v * 5, d = v * 3;
                float y = surface.vertices[s + 1], z = surface.vertices[s + 2];
                Stroke stroke = strokeAt(y, z);
                float[] a = INSIGNIA_STROKES[stroke.segment], b = INSIGNIA_STROKES[stroke.segment + 1];
                float centreY = a[0] + (b[0] - a[0]) * stroke.along;
                float centreZ = a[1] + (b[1] - a[1]) * stroke.along;
                var point = new Vector3f(tips[stroke.segment]).lerp(tips[stroke.segment + 1], stroke.along)
                        .fma(y - centreY, alongY).fma(z - centreZ, alongZ)
                        .fma(surface.vertices[s] - .0348f, normal)
                        .sub(center).mul(INSIGNIA_SCALE).add(center);
                positions[d] = point.x; positions[d + 1] = point.y; positions[d + 2] = point.z;
            }
            registered[i] = positions;
        }
        return registered;
    }

    private static void submit(PoseStack poses, SubmitNodeCollector out, Surface surface, float[] positions, float alpha, float seconds) {
        float[] uv = new float[positions.length / 3 * 2];
        for (int v = 0; v < positions.length / 3; v++) {
            uv[v * 2] = surface.vertices[v * 5 + 3]; uv[v * 2 + 1] = surface.vertices[v * 5 + 4];
        }
        out.order(2).submitCustomGeometry(poses, surface.material,
                (pose, vertices) -> emit(pose, vertices, positions, uv, surface.faces, surface.written, alpha, seconds));
    }

    private static void emit(PoseStack.Pose pose, VertexConsumer out, float[] positions, float[] uv, int[] faces,
                             int[] written, float alpha, float seconds) {
        boolean mirror = pose.pose().determinant3x3() < 0;
        int clock = Math.clamp(Math.round(seconds * 1024), 0, 65535);
        for (int f = 0; f < faces.length; f += 3) {
            int a = faces[f] * 3, b = faces[f + 1] * 3, c = faces[f + 2] * 3;
            float ux = positions[b] - positions[a], uy = positions[b + 1] - positions[a + 1], uz = positions[b + 2] - positions[a + 2];
            float vx = positions[c] - positions[a], vy = positions[c + 1] - positions[a + 1], vz = positions[c + 2] - positions[a + 2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            if (nx * nx + ny * ny + nz * nz < 1e-18f) continue;
            for (int corner = 0; corner < 4; corner++) {
                int v = faces[f + Math.min(mirror ? 3 - corner : corner, 2)], p = v * 3;
                out.addVertex(pose, positions[p], positions[p + 1], positions[p + 2]).setUv(uv[v * 2], uv[v * 2 + 1])
                        .setColor(clock >>> 8, written == null ? 255 : written[v], clock & 255, Math.round(alpha * 255));
            }
        }
    }

    private static Stroke strokeAt(float y, float z) {
        float nearest = Float.POSITIVE_INFINITY, alongStroke = 0;
        int segment = 0;
        for (int i = 0; i < INSIGNIA_STROKES.length - 1; i++) {
            float[] a = INSIGNIA_STROKES[i], b = INSIGNIA_STROKES[i + 1];
            float dy = b[0] - a[0], dz = b[1] - a[1];
            float along = Math.clamp(((y - a[0]) * dy + (z - a[1]) * dz) / (dy * dy + dz * dz), 0, 1);
            float py = y - a[0] - along * dy, pz = z - a[1] - along * dz;
            float distance = py * py + pz * pz;
            if (distance < nearest) {
                nearest = distance;
                segment = i; alongStroke = along;
            }
        }
        return new Stroke(segment, alongStroke);
    }

    private static int writtenAt(float y, float z) {
        Stroke stroke = strokeAt(y, z);
        float[] a = INSIGNIA_STROKES[stroke.segment], b = INSIGNIA_STROKES[stroke.segment + 1];
        float time = a[2] + (b[2] - a[2]) * stroke.along;
        return Math.clamp(Math.round((time - INSIGNIA_START) / (INSIGNIA_FINISH - INSIGNIA_START) * 255), 0, 255);
    }

    private static float envelope(float time, float start, float end) {
        return Math.clamp((time - start) / .12f, 0, 1) * Math.clamp((end - time) / .12f, 0, 1);
    }

    private static Surface loadSurface(String name, boolean dark) {
        try (var in = open("geometry/" + name + ".bin")) {
            if (in.readInt() != 0x4b465331) throw new IOException("Kunai FX surface header");
            int vertices = count(in, 65535), triangles = count(in, 65535);
            float[] rows = floats(in, vertices * 5);
            int[] faces = indices(in, triangles * 3, vertices);
            if (in.read() != -1) throw new IOException("Kunai FX trailing data");
            int[] written = name.startsWith("kunai_native_w_") ? new int[vertices] : null;
            if (written != null)
                for (int v = 0; v < vertices; v++) written[v] = writtenAt(rows[v * 5 + 1], rows[v * 5 + 2]);
            return new Surface(rows, faces, written, material(name, dark));
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }

    private static RenderType material(String name, boolean dark) {
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET, RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/" + name))
                .withVertexShader(Duet.id("core/kunai_fx")).withFragmentShader(Duet.id("core/kunai_fx"))
                .withShaderDefine(dark ? "KUNAI_DARK" : name.equals("kunai_native_smear") ? "KUNAI_SMEAR" : "KUNAI_ENERGY")
                .withShaderDefine(name.startsWith("kunai_native_w_") ? "KUNAI_INSIGNIA" : "KUNAI_OTHER")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0).withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(dark ? BlendFunction.TRANSLUCENT : BlendFunction.LIGHTNING))
                .withCull(false).build());
        return RenderTypeInvoker.apexduet$create(name, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/" + name + ".png")).sortOnUpload().createRenderSetup());
    }

    private static DataInputStream open(String path) throws IOException {
        var stream = KunaiNativeFx.class.getResourceAsStream("/assets/apexduet/" + path);
        if (stream == null) throw new IOException("Missing Kunai FX: " + path);
        return new DataInputStream(new BufferedInputStream(stream));
    }
    private static int count(DataInputStream in, int limit) throws IOException {
        int value = in.readInt();
        if (value < 1 || value > limit) throw new IOException("Kunai FX dimensions");
        return value;
    }
    private static float finite(DataInputStream in) throws IOException {
        float value = in.readFloat();
        if (!Float.isFinite(value)) throw new IOException("Kunai FX nonfinite value");
        return value;
    }
    private static float[] floats(DataInputStream in, int count) throws IOException {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) values[i] = finite(in);
        return values;
    }
    private static int[] indices(DataInputStream in, int count, int vertices) throws IOException {
        int[] values = new int[count];
        for (int i = 0; i < count; i++) {
            values[i] = in.readUnsignedShort();
            if (values[i] >= vertices) throw new IOException("Kunai FX vertex index");
        }
        return values;
    }
    private KunaiNativeFx() {}
}
