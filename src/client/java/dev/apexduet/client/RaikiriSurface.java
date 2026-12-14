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
import net.minecraft.util.LightCoordsUtil;

final class RaikiriSurface {
    private static RenderType surface;

    static void init() {
        if (surface != null) return;
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/raikiri"))
                .withVertexShader(Duet.id("core/greatsword"))
                .withFragmentShader(Duet.id("core/raikiri"))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
                .withVertexBinding(0,DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,true))
                .withColorTargetState(ColorTargetState.DEFAULT).withCull(false).build());
        surface = RenderTypeInvoker.apexduet$create("raikiri",RenderSetup.builder(pipeline)
                .withTexture("Sampler0",Duet.id("textures/item/raikiri.png")).useLightmap().createRenderSetup());
    }

    static void submit(Mesh mesh,PoseStack poses,SubmitNodeCollector out,int light) {
        init();
        int levels = LightCoordsUtil.block(light) | (LightCoordsUtil.sky(light) << 4);
        mesh.submitSurface(poses,out,surface,levels/255f);
    }
    private RaikiriSurface() {}
}
