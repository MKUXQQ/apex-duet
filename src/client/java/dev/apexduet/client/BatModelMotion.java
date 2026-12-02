package dev.apexduet.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.GrandSlamMotion.*;

final class BatModelMotion {
    static final int COUNT=8, COWL=0, CROWN=1, TAPE=2, REGRIP=3, FLIP=4, SHOULDER=5, BALANCE=6, TAP=7;
    static final float ENTER=.24f, EXIT=.27f, UNIT=SCALE/48f;
    private static final float RAD=(float)Math.PI/180f;
    private static final Pose[] STAGE={
        new Pose(.18f,-.49f,-1.40f,23,-40,0),new Pose(.12f,-.49f,-1.44f,21,-43,0),
        new Pose(.23f,-.51f,-1.29f,45,-25,0),new Pose(.25f,-.33f,-1.05f,69,-37,2),
        new Pose(.12f,-.48f,-1.57f,11,-52,0),new Pose(.17f,-.44f,-1.12f,58,-40,0),
        new Pose(.08f,-.57f,-1.50f,2,-31,0),new Pose(.20f,-.48f,-1.38f,32,-44,0)
    };
    private record Clip(float length,Channel grip,Channel direction,Channel roll) {}
    private static final Clip[] CLIPS=read();
    private static final Vector3f RELEASE=sample(FLIP,.42f).grip(), CATCH=sample(FLIP,1.39f).grip();

    // Time and value handles are independent for each axis in Blockbench.
    private static final class Channel {
        final float[] keys;
        Channel(DataInputStream stream)throws IOException {
            int count=stream.readInt();
            if(count<2||count>4096)throw new IOException("Invalid Grand Slam channel length: "+count);
            keys=new float[count*16];
            for(int i=0;i<keys.length;i++)keys[i]=stream.readFloat();
        }
        private static float bezier(float a,float b,float c,float d,float u) {
            float v=1-u;
            return v*v*(v*a+3*u*b)+u*u*(3*v*c+u*d);
        }
        Vector3f at(float t) {
            int lo=0,hi=keys.length/16-1;
            while(hi-lo>1){
                int m=(lo+hi)>>>1;
                if(keys[m*16]<=t)lo=m;else hi=m;
            }
            int a=lo*16,b=hi*16;
            float t0=keys[a],t1=keys[b],dt=t1-t0;
            float u=Math.clamp((t-t0)/dt,0f,1f);
            Vector3f out=new Vector3f();
            for(int i=0;i<3;i++) {
                float tr=keys[a+10+i],tl=keys[b+4+i],p=u;
                if(u>0&&u<1&&(Math.abs(tr-dt/3)>1e-5f||Math.abs(tl+dt/3)>1e-5f)){
                    float l=0,r=1;
                    for(int k=0;k<18;k++){
                        p=(l+r)*.5f;
                        if(bezier(t0,t0+tr,t1+tl,t1,p)<t)l=p;else r=p;
                    }
                }
                float v0=keys[a+1+i],v1=keys[b+1+i];
                out.setComponent(i,bezier(v0,v0+keys[a+13+i],v1+keys[b+7+i],v1,p));
            }
            return out;
        }
    }
    private static Clip[] read() {
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(BatModelMotion.class
                .getResourceAsStream("/assets/apexduet/animations/grand_slam_inspect.bin"))))) {
            if(in.readInt()!=0x4753414d||in.readInt()!=1||in.readInt()!=COUNT)throw new IOException("Invalid Grand Slam tracks");
            Clip[] clips=new Clip[COUNT];
            for(int i=0;i<COUNT;i++)clips[i]=new Clip(in.readFloat(),new Channel(in),new Channel(in),new Channel(in));
            return clips;
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    static float duration(int i){return ENTER+CLIPS[i].length+EXIT;}
    static float takeTime(int i,float t){return Math.clamp(t-ENTER,0f,CLIPS[i].length);}
    private static Pose sample(int i,float t){
        var c=CLIPS[i];var stage=STAGE[i];var frame=stage.rotation();
        Vector3f point=frame.transform(c.grip.at(t).mul(UNIT)).add(stage.x(),stage.y(),stage.z());
        Vector3f d=c.direction.at(t),r=c.roll.at(t);
        Quaternionf q=frame.rotateZ(d.z*RAD).rotateY(d.y*RAD).rotateX(d.x*RAD)
                .rotateZ(r.z*RAD).rotateY(r.y*RAD).rotateX(r.x*RAD);
        return new Pose(point.x,point.y,point.z,stage.angle()+d.z,stage.depth()+d.x,stage.twist()+r.y,q);
    }
    static Pose pose(int i,float t,Pose carrying){
        Pose body=sample(i,takeTime(i,t));
        if(t<ENTER)return carrying.mix(body,ease(0,ENTER,t));
        return body.mix(carrying,ease(ENTER+CLIPS[i].length,duration(i),t));
    }
    static Vector3f freeHand(float t) {
        float f=ease(.42f,1.39f,t);
        return new Vector3f(RELEASE).lerp(CATCH,f)
                .add(0,-.052f*4*f*(1-f),.025f*4*f*(1-f));
    }
    private BatModelMotion(){}
}
