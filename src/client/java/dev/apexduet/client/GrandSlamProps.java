package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.apexduet.Duet;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;
import static dev.apexduet.client.GrandSlamMotion.*;

final class GrandSlamProps {
    private static final int OVERLAY=OverlayTexture.NO_OVERLAY;
    private static final Identifier ATLAS=Duet.id("textures/item/bat_inspect.png");
    private static final int[] SECTIONS=sections();
    private static final float TAU=(float)(Math.PI*2);

    private static final class Kit {
        static final Mesh CANISTER=mesh("canister"), CELL=mesh("cell"), FLYER=mesh("flyer"), DECK=mesh("deck");
        static final Mesh[] CARDS={mesh("card_a"),mesh("card_b"),mesh("card_c")};
        static Mesh mesh(String name){return new Mesh("bat_"+name,"bat_inspect");}
    }
    private static int[] sections(){
        int[] ends=new int[5];
        try(var stream=new DataInputStream(Objects.requireNonNull(GrandSlamProps.class.getResourceAsStream(
                "/assets/apexduet/geometry/grand_slam_sections.bin")))){
            for(int i=1;i<ends.length;i++)ends[i]=ends[i-1]+stream.readInt();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
        return ends;
    }
    private static void part(PoseStack p,SubmitNodeCollector c,int light,Mesh mesh,Pose pose,float scale){
        p.pushPose();p.translate(pose.x(),pose.y(),pose.z());p.rotate(pose.rotation());
        p.scale(scale,scale,scale);mesh.submit(p,c,light,OVERLAY);p.popPose();
    }
    private static void section(PoseStack p,SubmitNodeCollector c,int light,int i){
        Mesh.GRAND_SLAM.submitRange(p,c,light,OVERLAY,-1,SECTIONS[i],SECTIONS[i+1]);
    }
    static void weapon(PoseStack p,SubmitNodeCollector c,int light,Pose rig,int variant,float t,float clock,
                       boolean showPilot,float activation){
        p.pushPose();p.translate(rig.x(),rig.y(),rig.z());p.rotate(rig.rotation());
        p.scale(SCALE,SCALE,SCALE);p.translate(-.5f,-GRIP_Y,-.5f);
        float open=variant==REFUEL?window(6.17f,7.04f,11.81f,12.47f,t):0;
        if(open<.001f)Mesh.GRAND_SLAM.submit(p,c,light,OVERLAY);
        else{
            section(p,c,light,0);
            p.pushPose();p.translate(0,38f/48,0);p.scale(1,1-open*.88f,1);p.translate(0,-38f/48,0);
            section(p,c,light,1);p.popPose();
            for(int i=2;i<=3;i++){
                float side=i==2?-1:1,hinge=.5f+side*1.52f/48;
                p.pushPose();p.translate(hinge,38f/48,.5f);p.rotateDegrees(Axis.ZP,-side*35*open);
                p.translate(-hinge,-38f/48,-.5f);section(p,c,light,i);p.popPose();
            }
        }
        p.translate(.5f,44.9f/48,.5f);
        float pilot=showPilot?1:0;
        if(variant==REFUEL)pilot*=1-window(.56f,1.00f,12.60f,13.02f,t);
        float ignition=variant==REFUEL?window(12.9f,13.17f,16.72f,17.42f,t):0;
        if(pilot>.01f||ignition>.01f||activation>.01f)
            jets(p,c,clock,pilot,ignition,activation);
        p.popPose();
    }
    static void inspection(PoseStack p,SubmitNodeCollector c,int light,int variant,float t,Pose rig){
        switch(variant){
            case THERMITE -> {
                Pose can=GrandSlamRetail.prop(0,t);
                part(p,c,light,Kit.CANISTER,can,1.14f);
                burst(p,c,GrandSlamRetail.prop(0,3.8f).grip(),t-3.8f,false);
            }
            case FLYER,HEAVY_FLYER -> {
                // The two independent retail drone tracks share their terminal pose (frame 218).
                int id=t<218f/30?1:2;
                Pose fly=GrandSlamRetail.prop(id,id==1?t:t-218f/30);
                if(t>.04f)part(p,c,light,Kit.FLYER,fly,2.0f);
                burst(p,c,GrandSlamRetail.prop(1,3.1f).grip(),t-3.10f,true);
                burst(p,c,GrandSlamRetail.prop(2,7.44f-218f/30).grip(),t-7.44f,true);
            }
            case REFUEL -> {
                if(t>6.25f&&t<12.28f)part(p,c,light,Kit.CELL,GrandSlamRetail.battery(t),1.22f*SCALE/1.48f);
            }
            case CARDS -> {
                for(int i=0;i<3;i++)part(p,c,light,Kit.CARDS[i],GrandSlamRetail.prop(3+i,t),.84f);
            }
            default -> {}
        }
    }

    private static void jets(PoseStack p,SubmitNodeCollector c,float clock,float pilot,float fire,float activation){
        c.submitCustomGeometry(p,RenderTypes.entityTranslucentEmissive(ATLAS),(pose,v)->{
            for(int j=0;j<2;j++)for(int shell=0;shell<2;shell++){
                float side=j==0?-1:1,scale=shell==0?1:.48f;
                float length=(pilot*.061f+activation*.22f+fire*(.24f+.06f*(float)Math.sin(clock*21+j)))
                        *(shell==0?1:.72f);
                for(int n=0;n<5;n++)for(int i=0;i<6;i++){
                    float a=n/5f,b=(n+1)/5f;
                    jetVertex(pose,v,side,clock,fire,activation,length,scale,shell,a,i);
                    jetVertex(pose,v,side,clock,fire,activation,length,scale,shell,b,i);
                    jetVertex(pose,v,side,clock,fire,activation,length,scale,shell,b,i+1);
                    jetVertex(pose,v,side,clock,fire,activation,length,scale,shell,a,i+1);
                }
            }
        });
    }
    private static void jetVertex(PoseStack.Pose p,VertexConsumer v,float side,float clock,float fire,float activation,
                                  float length,float scale,int shell,float u,int i){
        float a=i*TAU/6,flutter=(float)Math.sin(clock*25+side*3-u*7);
        float radius=(.0125f+.023f*fire+.009f*activation)*scale*(1-u)*(.74f+.36f*(float)Math.sin(u*4));
        float x=side*(.022f+length*u*(.68f+fire*.70f))+.017f*u*flutter+(float)Math.cos(a)*radius;
        float y=.002f+length*u*(.66f-.94f*fire)+.011f*flutter*u*u;
        float z=.007f+length*u*.19f+(float)Math.sin(a)*radius;
        float hot=Math.max(fire,activation),core=(1-u)*(shell==1?1:.52f);
        vertex(p,v,x,y,z,(int)(96+155*Math.max(hot,core)),(int)(221-hot*126+core*54),
                (int)(255-hot*212+core*37),(int)((shell==1?238:140)*(1-u*u)));
    }
    private static void burst(PoseStack p,SubmitNodeCollector c,Vector3f at,float age,boolean violet){
        if(age<0||age>.39f)return;
        float u=age/.39f,size=.016f+.14f*ease(0,.39f,age);
        p.pushPose();p.translate(at.x,at.y,at.z);
        c.submitCustomGeometry(p,RenderTypes.entityTranslucentEmissive(ATLAS),(pose,v)->{
            for(int i=0;i<9;i++){
                float a=i*TAU/9+.24f,dx=(float)Math.cos(a),dy=(float)Math.sin(a);
                float radius=size*(i%2==0?1.32f:.81f),width=.014f*(1-u),inner=radius*u*.83f;
                int alpha=(int)(238*(1-u));
                vertex(pose,v,inner*dx,inner*dy,0,255,240,224,alpha);
                vertex(pose,v,(inner+radius)*.5f*dx-width*dy,(inner+radius)*.5f*dy+width*dx,0,255,190,225,alpha);
                vertex(pose,v,radius*dx,radius*dy,0,255,violet?70:140,violet?242:53,0);
                vertex(pose,v,(inner+radius)*.5f*dx+width*dy,(inner+radius)*.5f*dy-width*dx,0,200,120,252,alpha);
            }
        });p.popPose();
    }
    static void sweep(PoseStack p,SubmitNodeCollector c,int style,float t){
        // AE_MELEE_ATTACK is on frame 9, except the hammer action on frame 12 (30 fps).
        float hit=style==11?.40f:.30f;
        if(t<hit-.16f||t>hit+.07f)return;
        final int count=9;
        Vector3f[] heel=new Vector3f[count+1],tip=new Vector3f[count+1];
        for(int i=0;i<=count;i++){
            Pose old=GrandSlamRetail.sample(GrandSlamRetail.HIT,style,t-i*.063f/count).bat();
            heel[i]=GrandSlamHands.socket(old,36.8f);tip[i]=GrandSlamHands.socket(old,44.5f);
        }
        if(tip[0].distanceSquared(tip[count])<.009f)return;
        float amount=window(hit-.16f,hit-.10f,hit+.018f,hit+.07f,t);
        c.submitCustomGeometry(p,RenderTypes.entityTranslucentEmissive(ATLAS),(pose,v)->{
            for(int i=0;i<count;i++){
                int a=(int)(108*amount*(1-i/(float)count)),b=(int)(108*amount*(1-(i+1)/(float)count));
                point(pose,v,tip[i],220,243,255,a);point(pose,v,heel[i],77,166,228,a/7);
                point(pose,v,heel[i+1],70,139,205,b/7);point(pose,v,tip[i+1],173,224,255,b);
            }
        });
    }
    private static void point(PoseStack.Pose p,VertexConsumer v,Vector3f at,int r,int g,int b,int a){
        vertex(p,v,at.x,at.y,at.z,r,g,b,a);
    }
    private static void vertex(PoseStack.Pose p,VertexConsumer v,float x,float y,float z,int r,int g,int b,int a){
        v.addVertex(p,x,y,z).setColor(Math.min(255,r),Math.min(255,g),Math.min(255,b),a)
                .setUv(18f/256,81.5f/128).setOverlay(OVERLAY).setLight(0xf000f0).setNormal(p,0,0,1);
    }
    private GrandSlamProps(){}
}
