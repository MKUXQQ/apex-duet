package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public record FoxBladeItemModel(String blade) implements NoDataSpecialModelRenderer {
    static final Mesh RIGHT=new Mesh("fox_blades_right","fox_blades"),
            LEFT=new Mesh("fox_blades_left","fox_blades");
    private static final Identifier STEEL=Duet.id("textures/item/fox_blades_steel.png");
    static void submitBlade(PoseStack p,SubmitNodeCollector c,int light,boolean right,
                            FoxBladeMotion.Clip clip,float t,boolean litDraw){
        Mesh mesh=right?RIGHT:LEFT;
        mesh.submit(p,c,light,OverlayTexture.NO_OVERLAY);
        float it=FoxBladeVfx.coatingTime(clip,t,litDraw);
        if(it>1.0f && it<2.47f){
            mesh.overlayStrip(p,c,light,OverlayTexture.NO_OVERLAY,STEEL,100f/256,
                    u->FoxBladeVfx.ink((float)u,it));
        }
    }
    public record Definition(String blade) implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC=Codec.STRING.optionalFieldOf("blade","pair").xmap(Definition::new,Definition::blade);
        public MapCodec<Definition> type(){return CODEC;}
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx){return new FoxBladeItemModel(blade);}
    }
    public void submit(PoseStack p,SubmitNodeCollector c,int light,int overlay,boolean foil,int outline){
        boolean pair=blade.equals("pair");
        var mc=net.minecraft.client.Minecraft.getInstance();
        float clock=mc.level==null?0:(mc.level.getGameTime()%24000L+mc.getDeltaTracker().getGameTimeDeltaPartialTick(false))*.05f;
        for(int h=0;h<(pair?2:1);h++){
            boolean right=pair?h==0:!blade.equals("left");
            p.pushPose();
            if(pair){
                p.translate(right?.28f:.72f,right?.38f:.62f,right?.46f:.54f);
                p.rotateDegrees(Axis.ZP,right?20:200);
                p.scale(.83f,.83f,.83f);
            }else p.translate(.50f,.50f,.50f);
            (right?RIGHT:LEFT).submit(p,c,light,overlay);
            FoxBladeEffects.aura(p,c,FoxBladeMotion.Clip.IDLE,right,clock);
            p.popPose();
        }
    }
    public void getExtents(Consumer<Vector3fc> out){
        for(float x:new float[]{-.02f,1.26f})for(float y:new float[]{.14f,.86f})for(float z:new float[]{.41f,.59f})
            out.accept(new Vector3f(x,y,z));
    }
}
