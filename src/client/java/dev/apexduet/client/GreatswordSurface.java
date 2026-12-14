package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
import dev.apexduet.client.mixin.RenderTypeInvoker;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;

/** One depth-writing pass over the shared grip-local mesh. */
final class GreatswordSurface {
    private static RenderType surface;

    static void init() {
        if (surface != null) return;
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/greatsword"))
                .withVertexShader(Duet.id("core/greatsword"))
                .withFragmentShader(Duet.id("core/greatsword"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withCull(false).build());
        surface = RenderTypeInvoker.apexduet$create("greatsword", RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/greatsword.png"))
                .useLightmap().createRenderSetup());
    }

    static void submit(Mesh mesh, PoseStack poses, SubmitNodeCollector out, int light, int overlay) {
        // A special hurt/flash overlay needs the vanilla UV1 channel.
        if (overlay != OverlayTexture.NO_OVERLAY && overlay != 0) {
            mesh.submit(poses, out, light, overlay);
            return;
        }
        init();
        // submitSurface carries the transformed normal in RGB and one UNORM8 in A.
        int levels = LightCoordsUtil.block(light) | (LightCoordsUtil.sky(light) << 4);
        mesh.submitSurface(poses, out, surface, levels / 255f);
    }

    private GreatswordSurface() {}
}
