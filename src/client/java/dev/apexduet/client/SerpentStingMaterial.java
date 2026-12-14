package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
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
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

/** Original color and ILM-derived heat share the original Hooksword geometry. */
public final class SerpentStingMaterial {
    private static RenderType base, glow;

    public static RenderType base() { init(); return base; }
    public static RenderType glow() { init(); return glow; }

    private static void init() {
        if (base != null) return;
        base = create(false);
        glow = create(true);
    }

    private static RenderType create(boolean emissive) {
        String mode = emissive ? "glow" : "base";
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/serpent_sting_" + mode))
                .withVertexShader(Duet.id("core/dorsal_surface"))
                .withFragmentShader(Duet.id("core/serpent_sting"))
                .withShaderDefine(emissive ? "SERPENT_GLOW" : "SERPENT_BASE")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, !emissive))
                .withColorTargetState(emissive ? new ColorTargetState(BlendFunction.LIGHTNING) : ColorTargetState.DEFAULT)
                .withCull(false).build());
        return RenderTypeInvoker.apexduet$create("serpent_sting_" + mode, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/serpent_sting" + (emissive ? "_emissive" : "") + ".png"))
                .createRenderSetup());
    }

    private SerpentStingMaterial() {}
}
