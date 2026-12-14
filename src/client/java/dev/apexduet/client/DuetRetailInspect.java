package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Objects;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class DuetRetailInspect {
    private static final int STRIDE=55;
    private record Track(int count,float fps,float[] data){}
    private static final Track[] CLIPS=load();
    private static Track[] load(){
        var clips=new Track[10];
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                DuetRetailInspect.class.getResourceAsStream("/assets/apexduet/animations/duet_inspect_retail.bin"))))){
            if(in.readInt()!=0x44495231||in.readInt()!=clips.length)throw new IOException("duet inspections header");
            for(int i=0;i<clips.length;i++){
                int n=in.readInt();float fps=in.readFloat();
                if(n<2||n>8192||!(fps>0&&fps<=240)||in.readInt()!=STRIDE)throw new IOException("duet inspection "+i);
                float[] rows=new float[n*STRIDE];
                for(int j=0;j<rows.length;j++)rows[j]=in.readFloat();
                clips[i]=new Track(n,fps,rows);
            }
            if(in.read()!=-1)throw new IOException("duet inspections tail");
        }catch(IOException ex){throw new ExceptionInInitializerError(ex);}
        return clips;
    }
    public static float duration(int style){
        Track t=CLIPS[style];return (t.count-1)/t.fps;
    }
    private record Frame(float[] data,int a,int b,float mix){
        float at(int j){return data[a+j]+mix*(data[b+j]-data[a+j]);}
        Quaternionf q(int j){
            return new Quaternionf(data[a+j],data[a+j+1],data[a+j+2],data[a+j+3])
                    .slerp(new Quaternionf(data[b+j],data[b+j+1],data[b+j+2],data[b+j+3]),mix);
        }
        private boolean parked(int i){
            // Retail parks at y=-2.61 close to the camera; the thrown cap also goes below
            // y=-2 but remains visible several metres in front of it. Absent tracks use y=-8.
            return data[i+1]<-7f || data[i+1]<-2f&&data[i+2]>-.65f;
        }
        boolean visible(int j){
            return !parked(a+j) && (mix==0||!parked(b+j));
        }
        Motion.Pose pose(int pos,int rot){
            Vector3f e=q(rot).getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            return new Motion.Pose(at(pos),at(pos+1),at(pos+2),e.z,e.y,e.x);
        }
    }
    private static Frame frame(int style,float time){
        Track t=CLIPS[style];
        float f=Math.clamp(time*t.fps,0f,t.count-1f);
        int i=(int)f;
        return new Frame(t.data,i*STRIDE,Math.min(i+1,t.count-1)*STRIDE,f-i);
    }
    public static Motion.Pose wrist(int style,boolean right,float time){
        return frame(style,time).pose(right?0:3,right?9:16);
    }
    public static Motion.Pose blade(int style,boolean right,float time){
        return frame(style,time).pose(right?6:13,right?9:16);
    }
    // Meshes live in rig-local space. No item-display correction is applied to the props.
    private static final class Props {
        static final Mesh[] MESH={new Mesh("duet_cider_bottle","duet_cider"),new Mesh("duet_cider_cap","duet_cider"),
                new Mesh("duet_chopstick_left","duet_chopsticks"),new Mesh("duet_chopstick_right","duet_chopsticks"),
                new Mesh("duet_sushi","duet_sushi")};
    }
    static void draw(PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,int style,float time,boolean supportFree){
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        Frame f=frame(style,time);
        for(int h=0;h<2;h++){
            boolean right=h==0;
            if(!right&&!supportFree)continue;
            int g=right?6:13;
            if(!state.avatarRenderState.isInvisible)FirstPerson.arm(state,p,c,light,f.pose(right?0:3,g+3),right,mirror);
            p.pushPose();if(mirror)p.scale(-1,1,1);
            if(f.visible(g))submit(f,g,Mesh.BLADE,Motion.BLADE_SCALE,p,c,light);
            p.popPose();
        }
        if(style<2)return;
        p.pushPose();if(mirror)p.scale(-1,1,1);
        for(int n=0;n<5;n++){
            int g=20+7*n;
            if(f.visible(g))submit(f,g,Props.MESH[n],1,p,c,light);
        }
        p.popPose();
    }
    static void thirdPerson(PoseStack p,SubmitNodeCollector c,int light,int style,float time,boolean supportFree){
        thirdPerson(p,c,light,style,time,supportFree,-1);
    }
    static void thirdPerson(PoseStack p,SubmitNodeCollector c,int light,int style,float time,boolean supportFree,int hand){
        Frame f=frame(style,time);
        if(hand!=1&&f.visible(6))submit(f,6,Mesh.BLADE,Motion.BLADE_SCALE,p,c,light);
        if(hand!=0&&supportFree&&f.visible(13))submit(f,13,Mesh.BLADE,Motion.BLADE_SCALE,p,c,light);
        if(hand!=1&&style>=2)for(int n=0;n<5;n++){int g=20+7*n;if(f.visible(g))submit(f,g,Props.MESH[n],1,p,c,light);}
    }
    private static void submit(Frame f,int g,Mesh mesh,float scale,PoseStack p,SubmitNodeCollector c,int light){
        p.pushPose();p.translate(f.at(g),f.at(g+1),f.at(g+2));p.rotate(f.q(g+3));
        if(scale!=1)p.scale(scale,scale,scale);
        mesh.submit(p,c,light,OverlayTexture.NO_OVERLAY);p.popPose();
    }
    private DuetRetailInspect(){}
}
