package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import static dev.apexduet.client.FoxBladeMotion.Clip;

final class FoxBladeEffects {
    private static final RenderType MATERIAL=
        RenderTypes.entityTranslucentEmissive(Duet.id("textures/item/fox_blades_fx.png"));
    private static FoxBladeVfx.Sink vertices(PoseStack.Pose pose,VertexConsumer v){
        return (x,y,z,u,w,rgb,a)->v.addVertex(pose,x,y,z)
                .setColor(rgb>>16&255,rgb>>8&255,rgb&255,Math.round(255*a))
                .setUv(u,w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose,0,0,1);
    }
    static void trail(PoseStack stack,SubmitNodeCollector out,Clip clip,boolean right,float t){
        trail(stack,out,clip,right,t,false);
    }
    static void trail(PoseStack stack,SubmitNodeCollector out,Clip clip,boolean right,float t,boolean litDraw){
        if(clip==Clip.DRAW&&!litDraw || clip==Clip.SHEATHE || clip==Clip.IDLE || clip==Clip.SLASH_RIGHT&&!right
                || clip==Clip.SLASH_LEFT&&right || clip==Clip.COMBO_FINISH&&!right)return;
        // Capture the pose history now: custom geometry is submitted after the hands.
        var history=FoxBladeHands.bladeHistory(right);
        out.order(1).submitCustomGeometry(stack,MATERIAL,(p,v)->FoxBladeVfx.trail(vertices(p,v),clip,right,t,history,litDraw));
    }
    static void aura(PoseStack stack,SubmitNodeCollector out,Clip clip,boolean right,float t){
        aura(stack,out,clip,right,t,false);
    }
    static void aura(PoseStack stack,SubmitNodeCollector out,Clip clip,boolean right,float t,boolean litDraw){
        out.order(1).submitCustomGeometry(stack,MATERIAL,(p,v)->FoxBladeVfx.aura(vertices(p,v),clip,right,t,litDraw));
    }
    private FoxBladeEffects(){}
}
