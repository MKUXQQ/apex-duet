package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

/** Original surface and MER-masked crystal passes share the existing mesh vertices. */
final class DorsalDaggerMaterial {
    private static RenderType base,crystal;

    static RenderType base(){init();return base;}
    static RenderType crystal(){init();return crystal;}

    private static void init(){
        if(base!=null)return;
        base=create("dorsal_surface_base","dorsal_dagger",false);
        crystal=create("dorsal_surface_crystal","dorsal_dagger_emissive",true);
    }

    private static RenderType create(String name,String texture,boolean emissive){
        var builder=RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/"+name))
                .withVertexShader(Duet.id("core/dorsal_surface"))
                .withFragmentShader(Duet.id("core/dorsal_surface"))
                .withShaderDefine(emissive?"DORSAL_SURFACE_CRYSTAL":"DORSAL_SURFACE_BASE")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0,DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                // The same reverse-Z surface depth is retained for the crystal pass.
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,!emissive))
                .withColorTargetState(emissive?new ColorTargetState(BlendFunction.LIGHTNING):ColorTargetState.DEFAULT)
                .withCull(false);
        var pipeline=RenderPipelines.register(builder.build());
        var setup=RenderSetup.builder(pipeline)
                .withTexture("Sampler0",Duet.id("textures/item/"+texture+".png"));
        if(emissive)setup.sortOnUpload();
        return dev.apexduet.client.mixin.RenderTypeInvoker.apexduet$create(name,setup.createRenderSetup());
    }

    private DorsalDaggerMaterial(){}
}
