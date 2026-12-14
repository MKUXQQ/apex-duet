package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import dev.apexduet.client.mixin.RenderTypeInvoker;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Consumer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Classic rigid Kunai and its original, independently skinned file-inspect prop. */
public final class KunaiItemModel implements NoDataSpecialModelRenderer {
    static final float MODEL_SCALE = 1.0f;
    private static final Mesh BLADE = new Mesh("kunai_main", "kunai");
    private static final RenderType BASE = material(true);
    private static final RenderType GLOW = material(false);

    private static RenderType material(boolean base) {
        String pass = base ? "base" : "emissive";
        String texture = base ? "kunai_material" : "kunai_emissive";
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/kunai_" + pass))
                .withVertexShader(Duet.id("core/kunai"))
                .withFragmentShader(Duet.id("core/kunai"))
                .withShaderDefine(base ? "KUNAI_BASE" : "KUNAI_GLOW")
                .withBindGroupLayout(base ? BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2 : BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, base))
                .withColorTargetState(base ? ColorTargetState.DEFAULT : new ColorTargetState(BlendFunction.LIGHTNING))
                .withCull(false).build());
        var setup = RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/" + texture + ".png"));
        if (base) {
            setup.withTexture("Sampler1", Duet.id("textures/item/kunai_surface.png"));
            setup.withTexture("Sampler2", Duet.id("textures/item/kunai_specular.png"));
        }
        return RenderTypeInvoker.apexduet$create("kunai_" + pass, setup.createRenderSetup());
    }

    static void draw(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Sample sample,
                     KunaiMotion.Clip action, float time, int light) {
        // def_magazine is already a complete view-space transform, not a weapon child.
        poses.pushPose();
        var at = sample.knife();
        poses.translate(at.position().x, at.position().y, at.position().z);
        poses.rotate(at.rotation());
        poses.scale(at.scale().x, at.scale().y, at.scale().z);
        blade(poses, out);
        poses.popPose();
        if (action != null && action.name().equals("inspect_file") && time <= action.duration())
            FileProp.DATA.submit(poses, out, light, time);
        KunaiEffects.draw(poses, out, sample, action, time, light);
    }

    static void blade(PoseStack poses, SubmitNodeCollector out) {
        poses.pushPose();
        // Keep the native model's metre scale around its authored def_magazine grip.
        poses.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
        BLADE.submitSurface(poses, out, BASE, 1);
        BLADE.submitSurface(poses, out.order(1), GLOW, .95f);
        poses.popPose();
    }

    static void drawHeld(PoseStack poses, SubmitNodeCollector out) {
        // The entity caller supplies the grip transform; both passes use vanilla world depth.
        blade(poses, out);
    }

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        @Override public MapCodec<Definition> type() { return CODEC; }
        @Override public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return new KunaiItemModel();
        }
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector out, int light, int overlay,
                                 boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        blade(poses, out);
        poses.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        out.accept(new Vector3f(.5f - .00583f * MODEL_SCALE, .5f - .1165f * MODEL_SCALE, .5f - .0416f * MODEL_SCALE));
        out.accept(new Vector3f(.5f + .00583f * MODEL_SCALE, .5f + .2760f * MODEL_SCALE, .5f + .0416f * MODEL_SCALE));
    }

    private static Matrix4f matrix(float[] m) {
        return new Matrix4f(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0,
                m[2], m[6], m[10], 0, m[3], m[7], m[11], 1);
    }

    private static DataInputStream open(String path) throws IOException {
        var stream = KunaiItemModel.class.getResourceAsStream("/assets/apexduet/" + path);
        if (stream == null) throw new IOException("Missing Kunai asset: " + path);
        return new DataInputStream(new BufferedInputStream(stream));
    }

    static final class FileProp {
        static final FileProp DATA = load("kunai_folder", "kunai_folder_file");
        private final int influences;
        private final RenderType material;
        private final float[] rest, weights;
        private final byte[] joints;
        private final int[] triangles;
        private final Matrix4f[] inverseBind;
        private final KunaiMotion.Bone[][] frames;
        private final float fps;

        FileProp(float[] rest, float[] weights, byte[] joints, int[] triangles,
                 Matrix4f[] inverseBind, KunaiMotion.Bone[][] frames, float fps, int influences, String texture) {
            this.rest = rest; this.weights = weights; this.joints = joints; this.triangles = triangles;
            this.inverseBind = inverseBind; this.frames = frames; this.fps = fps;
            this.influences = influences;
            this.material = RenderTypes.entityCutout(Duet.id("textures/item/" + texture + ".png"));
        }

        static FileProp load(String geometry, String animation) {
            try (var in = open("geometry/" + geometry + ".bin");
                 var motion = open("animations/" + animation + ".bin")) {
                int magic = in.readInt();
                if (magic != 0x4b465031 && magic != 0x4b465032) throw new IOException("Kunai prop geometry header");
                int vertices = in.readInt(), faces = in.readInt(), bones = in.readInt();
                int influences = magic == 0x4b465032 ? in.readInt() : 4;
                if (vertices < 1 || vertices > 65535 || faces < 1 || bones < 1 || bones > 255 || influences < 1 || influences > 16)
                    throw new IOException("Kunai prop dimensions");
                String[] names = new String[bones];
                for (int j = 0; j < bones; j++) names[j] = in.readUTF();
                Matrix4f[] inverse = new Matrix4f[bones];
                for (int j = 0; j < bones; j++) {
                    float[] bind = new float[16];
                    for (int i = 0; i < 16; i++) bind[i] = in.readFloat();
                    inverse[j] = matrix(bind).invert();
                }
                float[] rest = new float[vertices * 8], weights = new float[vertices * influences];
                byte[] joints = new byte[vertices * influences];
                for (int v = 0; v < vertices; v++) {
                    for (int i = 0; i < 8; i++) rest[v * 8 + i] = in.readFloat();
                    for (int i = 0; i < influences; i++) {
                        joints[v * influences + i] = in.readByte();
                        if ((joints[v * influences + i] & 255) >= bones) throw new IOException("Kunai prop joint index");
                    }
                    for (int i = 0; i < influences; i++) weights[v * influences + i] = in.readFloat();
                }
                int[] indices = new int[faces * 3];
                for (int i = 0; i < indices.length; i++) {
                    indices[i] = in.readUnsignedShort();
                    if (indices[i] >= vertices) throw new IOException("Kunai folder vertex index");
                }
                if (in.read() != -1 || motion.readInt() != 0x4b464d31)
                    throw new IOException("Kunai folder animation header");
                int count = motion.readInt(), channels = motion.readInt();
                float fps = motion.readFloat();
                if (count < 2 || count > 2000 || channels != bones || !Float.isFinite(fps) || fps <= 0)
                    throw new IOException("Kunai folder animation dimensions");
                for (String joint : names) if (!joint.equals(motion.readUTF()))
                    throw new IOException("Kunai folder animation joint order");
                KunaiMotion.Bone[][] frames = new KunaiMotion.Bone[count][bones];
                for (int f = 0; f < count; f++) for (int j = 0; j < bones; j++) {
                    float[] row = new float[12];
                    for (int i = 0; i < 12; i++) row[i] = motion.readFloat();
                    var transform = matrix(row);
                    if (!transform.isFinite()) throw new IOException("Kunai folder nonfinite transform");
                    frames[f][j] = new KunaiMotion.Bone(transform.getTranslation(new Vector3f()),
                            transform.getUnnormalizedRotation(new Quaternionf()).normalize(),
                            transform.getScale(new Vector3f()));
                }
                if (motion.read() != -1) throw new IOException("Trailing Kunai folder data");
                return new FileProp(rest, weights, joints, indices, inverse, frames, fps, influences, geometry);
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }

        void submit(PoseStack poses, SubmitNodeCollector out, int light, float seconds) {
            float frame = Math.clamp(seconds * fps, 0, frames.length - 1);
            int lo = (int)frame, hi = Math.min(lo + 1, frames.length - 1);
            Matrix4f[] matrices = new Matrix4f[inverseBind.length];
            Matrix3f[] normals = new Matrix3f[inverseBind.length];
            for (int j = 0; j < inverseBind.length; j++) {
                var at = frames[lo][j].mix(frames[hi][j], frame - lo);
                matrices[j] = new Matrix4f().translationRotateScale(at.position(), at.rotation(), at.scale())
                        .mul(inverseBind[j]);
                normals[j] = new Matrix3f(matrices[j]);
                if (Math.abs(normals[j].determinant()) > 1e-12f) normals[j].invert().transpose();
            }
            float[] skinned = new float[rest.length / 8 * 6];
            var p = new Vector3f(); var n = new Vector3f();
            for (int v = 0; v < rest.length / 8; v++) for (int s = 0; s < influences; s++) {
                float weight = weights[v * influences + s];
                if (weight <= 0) continue;
                int joint = joints[v * influences + s] & 255, r = v * 8, dst = v * 6;
                matrices[joint].transformPosition(rest[r], rest[r+1], rest[r+2], p);
                normals[joint].transform(rest[r+5], rest[r+6], rest[r+7], n);
                skinned[dst] += p.x * weight * .0254f;
                skinned[dst+1] += p.y * weight * .0254f;
                skinned[dst+2] += p.z * weight * .0254f;
                skinned[dst+3] += n.x * weight; skinned[dst+4] += n.y * weight; skinned[dst+5] += n.z * weight;
            }
            out.submitCustomGeometry(poses, material,
                    (pose, vertices) -> {
                        boolean mirror = pose.pose().determinant3x3() < 0;
                        var normal = new Vector3f();
                        for (int face = 0; face < triangles.length; face += 3) for (int c = 0; c < 4; c++) {
                            int vertex = triangles[face + Math.min(mirror ? 3 - c : c, 2)];
                            int r = vertex * 8, k = vertex * 6;
                            normal.set(skinned[k+3], skinned[k+4], skinned[k+5]);
                            if (normal.lengthSquared() > 1e-12f) normal.normalize();
                            vertices.addVertex(pose, skinned[k], skinned[k+1], skinned[k+2])
                                    .setColor(255, 255, 255, 255).setUv(rest[r+3], rest[r+4])
                                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                                    .setNormal(pose, normal.x, normal.y, normal.z);
                        }
                    });
        }
    }
}
