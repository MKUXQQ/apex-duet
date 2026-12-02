package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import static dev.apexduet.client.Motion.*;

public final class Trail {
    private static final int SEGMENTS=12, STRIDE=6;
    private static final RenderType MATERIAL=RenderTypes.entityTranslucentEmissive(Duet.id("textures/item/props.png"));

    public static void submit(PoseStack stack,SubmitNodeCollector collector,Clip clip,
            boolean right,float time,int style,Carry carry,float partial,float seconds){
        float window=Math.min(time,switch(clip){
            case TRIAL,STRIKE->.105f;case LOOK,TOAST->.062f;default->.087f;
        });
        if(window<.016f||clip==Clip.TOAST&&!InspectProps.sabre(time))return;
        float[] path=new float[(SEGMENTS+1)*STRIDE];
        Vector3f tip=new Vector3f(),edge=new Vector3f();
        float travel=0;
        for(int i=0;i<=SEGMENTS;i++){
            float age=window*i/SEGMENTS,t=time-age;
            Pose carrying=carry.poseAtLag(right,partial,seconds,age);
            Pose wrist=FirstPerson.wristPose(clip,right,t,style,carrying);
            Pose blade=FirstPerson.weaponPose(clip,right,t,style,wrist);
            bladePoint(blade,TIP_X,TIP_Y,TIP_Z,tip);
            bladePoint(blade,.59f,.055f,0,edge);
            int j=i*STRIDE;
            path[j]=tip.x;path[j+1]=tip.y;path[j+2]=tip.z;
            path[j+3]=edge.x;path[j+4]=edge.y;path[j+5]=edge.z;
            if(i>0)travel+=tip.distance(path[j-STRIDE],path[j-STRIDE+1],path[j-STRIDE+2]);
        }
        float strength=smooth((travel-.067f)/.48f);
        if(strength<.018f)return;
        float width=.35f+.65f*strength;
        collector.submitCustomGeometry(stack,MATERIAL,(pose,v)->{
            for(int i=0;i<SEGMENTS;i++){
                int j=i*STRIDE,k=j+STRIDE;
                float a=1-(float)i/SEGMENTS,b=1-(float)(i+1)/SEGMENTS;
                float aw=width*(.34f+.66f*a),bw=width*(.34f+.66f*b);
                float af=strength*a*a,bf=strength*b*b;
                strip(pose,v,path,j,k,.00f,.055f,aw,bw,0xD7B4FF,0xA96BFF,188*af,168*af,188*bf,168*bf);
                strip(pose,v,path,j,k,.055f,1f,aw,bw,0xA96BFF,0x7928D8,137*af,0,137*bf,0);
            }
        });
    }

    private static void strip(PoseStack.Pose pose,VertexConsumer v,float[] p,int j,int k,
            float outer,float inner,float widthNow,float widthOld,int outerColor,int innerColor,
            float a,float b,float c,float d){
        vertex(pose,v,p,j,outer*widthNow,outerColor,a);
        vertex(pose,v,p,j,inner*widthNow,innerColor,b);
        vertex(pose,v,p,k,inner*widthOld,innerColor,d);
        vertex(pose,v,p,k,outer*widthOld,outerColor,c);
    }
    private static void vertex(PoseStack.Pose pose,VertexConsumer v,float[] p,int j,
            float u,int color,float alpha){
        v.addVertex(pose,p[j]+(p[j+3]-p[j])*u,p[j+1]+(p[j+4]-p[j+1])*u,
                p[j+2]+(p[j+5]-p[j+2])*u)
                .setColor((color>>16)&255,(color>>8)&255,color&255,Math.round(alpha))
                .setUv(.375f,.875f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose,0,0,1);
    }
}
