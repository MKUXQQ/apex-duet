package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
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

final class ShadowHookSurface {
    private static RenderType surface, effects;

    static void init() {
        if (surface != null) return;
        effects = create(true);
        surface = create(false);
    }

    private static RenderType create(boolean fx) {
        String name = fx ? "shadow_hook_fx" : "shadow_hook";
        var pipeline = RenderPipelines.register(RenderPipeline.builder(
                        RenderPipelines.GLOBALS_SNIPPET, RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/" + name))
                .withVertexShader(Duet.id(fx ? "core/fox_blade_texture" : "core/greatsword"))
                .withFragmentShader(Duet.id("core/" + name))
                .withBindGroupLayout(fx ? BindGroupLayouts.SAMPLER0 : BindGroupLayouts.SAMPLER0_SAMPLER2)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, !fx))
                .withColorTargetState(fx ? new ColorTargetState(BlendFunction.TRANSLUCENT) : ColorTargetState.DEFAULT)
                .withCull(false).build());
        var setup = RenderSetup.builder(pipeline).withTexture("Sampler0", Duet.id(
                fx ? "textures/effect/shadow_hook.png" : "textures/item/shadow_hook.png"));
        if (fx) setup.sortOnUpload(); else setup.useLightmap();
        return RenderTypeInvoker.apexduet$create(name, setup.createRenderSetup());
    }

    static RenderType effects() {
        init();
        return effects;
    }

    static void submit(Mesh mesh, PoseStack poses, SubmitNodeCollector out, int light) {
        init();
        int packed = LightCoordsUtil.block(light) | (LightCoordsUtil.sky(light) << 4);
        mesh.submitSurface(poses, out, surface, packed / 255f);
    }

    private ShadowHookSurface() {}
}
