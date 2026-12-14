package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import dev.apexduet.client.mixin.RenderTypeInvoker;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class RaptorClawItemModel implements NoDataSpecialModelRenderer {
    private static final Mesh DISPLAY = new Mesh("raptor_display", "raptor_claw");
    private static final Mesh CELL = new Mesh("bat_cell", "bat_inspect");
    private static final Mesh[] BODY = {
        new Mesh("raptor_knife_handle", "raptor_claw"),
        new Mesh("raptor_knife_holder", "raptor_claw"),
        new Mesh("raptor_knife_blade", "raptor_claw")
    };
    private static final Mesh[] HOLO = new Mesh[RaptorClawMotion.hologramParts()];
    private static final RenderType BASE = material("base", "raptor_claw");
    private static final RenderType GLOW = material("glow", "raptor_claw_emissive");
    private static final RenderType PROJECTION = material("holo", "raptor_claw_holo");
    private static final RenderType SMEAR = material("smear", "raptor_claw_smear");
    private static final SmearTopology SMEAR_TOPOLOGY = readSmear();

    static {
        for (int i = 0; i < HOLO.length; i++)
            HOLO[i] = new Mesh("raptor_holo_" + i, "raptor_claw_holo");
    }

    private static RenderType material(String mode, String texture) {
        boolean base = mode.equals("base");
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/raptor_" + mode))
                .withVertexShader(Duet.id("core/dorsal_surface"))
                .withFragmentShader(Duet.id("core/raptor_claw"))
                .withShaderDefine(base ? "RAPTOR_BASE" : "RAPTOR_EMISSIVE")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, base))
                .withColorTargetState(base ? ColorTargetState.DEFAULT : new ColorTargetState(BlendFunction.LIGHTNING))
                .withCull(base).build());
        return RenderTypeInvoker.apexduet$create("raptor_" + mode, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/" + texture + ".png"))
                .createRenderSetup());
    }

    private static void move(PoseStack poses, RaptorClawMotion.Bone at) {
        var p = at.position();
        poses.translate(p.x, p.y, p.z);
        poses.rotate(at.rotation());
        var scale = at.scale();
        poses.scale(scale.x, scale.y, scale.z);
    }

    static void draw(PoseStack poses, SubmitNodeCollector out, RaptorClawMotion.Sample sample,
                     RaptorClawMotion.Bone[] hologram, float hologramOpacity, float[] smear) {
        RaptorClawMotion.Bone[] parts = {sample.handle(), sample.pivot(), sample.blade()};
        for (int i = 0; i < BODY.length; i++) {
            poses.pushPose();
            move(poses, parts[i]);
            BODY[i].submitSurface(poses, out, BASE, 1);
            BODY[i].submitSurface(poses, out.order(1), GLOW, .85f);
            poses.popPose();
        }
        if (hologram != null && hologramOpacity > .007f) {
            for (int i = 0; i < HOLO.length; i++) {
                if (hologram[i].position().distanceSquared(sample.pivot().position()) > .25f) continue;
                poses.pushPose();
                move(poses, hologram[i]);
                HOLO[i].submitSurface(poses, out.order(2), PROJECTION, hologramOpacity);
                poses.popPose();
            }
        }
        if (smear != null && smear[0] > .012f) drawSmear(poses, out, smear);
    }

    private record SmearTopology(int[] indices, float[] uv) {}

    private static SmearTopology readSmear() {
        try (var input = new DataInputStream(Objects.requireNonNull(RaptorClawItemModel.class
                .getResourceAsStream("/assets/apexduet/geometry/raptor_smear.bin")))) {
            if (input.readInt() != 0x52505331) throw new IOException("Invalid Raptor's Claw smear mesh");
            int faces = input.readInt();
            if (faces < 1 || faces > 256) throw new IOException("Invalid smear face count");
            int[] indices = new int[faces * 3];
            float[] uv = new float[indices.length * 2];
            for (int i = 0; i < indices.length; i++) indices[i] = input.readUnsignedShort();
            for (int i = 0; i < uv.length; i++) uv[i] = input.readFloat();
            return new SmearTopology(indices, uv);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void drawSmear(PoseStack poses, SubmitNodeCollector out, float[] motion) {
        out.order(2).submitCustomGeometry(poses, SMEAR, (pose, vertices) -> {
            int alpha = Math.round(motion[0] * 216);
            for (int i = 0; i < SMEAR_TOPOLOGY.indices.length; i += 3) {
                for (int corner = 0; corner < 4; corner++) {
                    int vertex = i + Math.min(corner, 2);
                    int j = 1 + SMEAR_TOPOLOGY.indices[vertex] * 3;
                    vertices.addVertex(pose, motion[j], motion[j+1], motion[j+2])
                            .setUv(SMEAR_TOPOLOGY.uv[vertex*2], SMEAR_TOPOLOGY.uv[vertex*2+1])
                            .setColor(128, 128, 255, alpha);
                }
            }
        });
    }

    static void drawCell(PoseStack poses, SubmitNodeCollector out, int light,
                         RaptorClawMotion.Sample sample, float time, float duration) {
        if (time < .56f || time > duration-.30f) return;
        var left = sample.left();
        var blade = sample.blade();
        // The cell has no separate bone in the weapon export. Track the left hand
        // for the pickup, follow the physical tip during the balance, then catch it.
        Vector3f held = new Vector3f(left.tip()).add(0,.024f,-.042f);
        Vector3f balanced = new Vector3f(-.02654f,-.09947f,0)
                .rotate(blade.rotation()).add(blade.position()).add(0,.081f,-.010f);
        float toss = envelope(2.92f,4.52f,time);
        float onTip = curve(3.75f,4.59f,time)*(1-curve(9.22f,10.14f,time));
        float catchArc = envelope(9.03f,10.67f,time);
        var center = held.lerp(balanced,onTip).add(0,.20f*toss+.18f*catchArc,0);
        float phase = Math.max(0,time-2.9f);
        float lift = curve(.56f,1.32f,time)*(1-curve(duration-.95f,duration-.30f,time));
        poses.pushPose();
        poses.translate(center.x, center.y-.19f*(1-lift), center.z);
        poses.rotateDegrees(Axis.ZP, 66 + 23*(float)Math.sin(phase*3.4f));
        poses.rotateDegrees(Axis.XP, -24 + 18*(float)Math.sin(phase*2.7f));
        poses.rotateDegrees(Axis.YP, phase*218);
        poses.scale(1.50f,1.50f,1.50f);
        CELL.submit(poses,out,light,OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    private static float envelope(float start, float end, float time) {
        return (float)Math.sin(Math.PI * Math.clamp((time-start)/(end-start),0,1));
    }

    private static float curve(float start, float end, float time) {
        float t = Math.clamp((time-start)/(end-start),0,1);
        return t*t*(3-2*t);
    }

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        @Override public MapCodec<Definition> type() { return CODEC; }
        @Override public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return new RaptorClawItemModel();
        }
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector out, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.56f, .48f, .5f);
        DISPLAY.submitSurface(poses, out, BASE, 1);
        DISPLAY.submitSurface(poses, out.order(1), GLOW, .95f);
        poses.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        out.accept(new Vector3f(.19f,.26f,.47f));
        out.accept(new Vector3f(.62f,.75f,.53f));
    }
}
