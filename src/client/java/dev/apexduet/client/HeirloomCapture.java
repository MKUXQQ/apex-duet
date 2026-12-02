package dev.apexduet.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The grip and both palms share a source frame even during a toss or handoff. */
final class HeirloomCapture {
    static final int BAT_DRAW=0, BAT_HIT=1, BAT_LOOK=2, DUET_DRAW=3, DUET_HIT=4, DUET_LOOK=5;
    private static final float RAD=(float)(Math.PI/180);
    record Sample(Vector3f main,Vector3f support,Vector3f grip,Quaternionf orientation) {
        GrandSlamMotion.Pose bat(){
            Vector3f e=orientation.getEulerAnglesZXY(new Vector3f()).div(RAD);
            return new GrandSlamMotion.Pose(grip.x,grip.y,grip.z,e.z,e.x,e.y,orientation);
        }
        Motion.Pose twin(boolean right){
            Vector3f e=orientation.getEulerAnglesZYX(new Vector3f()).div(RAD);
            Vector3f p=right?main:support;
            return new Motion.Pose(p.x,p.y,p.z,e.z,e.y,e.x);
        }
    }
    private record Track(int frames,int stride,float[] rows){
        Sample sample(float progress,boolean right){
            float frame=Math.clamp(progress,0f,1f)*(frames-1);
            int i=(int)frame,a=i*stride,b=Math.min(i+1,frames-1)*stride;
            float f=frame-i;
            int grip=right||stride==13?6:13;
            Quaternionf q=rotation(a+grip+3).slerp(rotation(b+grip+3),f);
            return new Sample(point(a,b,f,0),point(a,b,f,3),point(a,b,f,grip),q);
        }
        private Quaternionf rotation(int i){return new Quaternionf(rows[i],rows[i+1],rows[i+2],rows[i+3]);}
        private Vector3f point(int a,int b,float f,int j){
            return new Vector3f(rows[a+j]+f*(rows[b+j]-rows[a+j]),
                    rows[a+j+1]+f*(rows[b+j+1]-rows[a+j+1]),rows[a+j+2]+f*(rows[b+j+2]-rows[a+j+2]));
        }
    }
    private static final Track[][] CLIPS=load();
    private static Track[][] load(){
        Track[][] groups=new Track[6][];
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                HeirloomCapture.class.getResourceAsStream("/assets/apexduet/animations/heirloom_hands.bin"))))){
            if(in.readInt()!=0x48505631)throw new IOException("heirloom POV header");
            for(int g=0;g<groups.length;g++){
                int stride=g<3?13:20;
                groups[g]=new Track[in.readInt()];
                for(int i=0;i<groups[g].length;i++){
                    int n=in.readInt();
                    float[] rows=new float[n*stride];
                    for(int k=0;k<rows.length;k++)rows[k]=in.readFloat();
                    groups[g][i]=new Track(n,stride,rows);
                }
            }
            if(in.read()!=-1)throw new IOException("heirloom POV tail");
        }catch(IOException e){throw new ExceptionInInitializerError(e);}
        return groups;
    }
    static Sample bat(int group,int style,float progress){return CLIPS[group][style].sample(progress,true);}
    static Sample duet(Motion.Clip clip,boolean right,float time,int style){
        int group,variant=style;
        float duration=Motion.duration(clip,style);
        switch(clip){
            case DRAW -> group=DUET_DRAW;
            case STRIKE -> group=DUET_HIT;
            case LOOK,TRIAL,CROSS_PASS,HIGH_CATCH -> {
                group=DUET_LOOK;variant=clip==Motion.Clip.LOOK?0:1;
                if(clip==Motion.Clip.CROSS_PASS||clip==Motion.Clip.HIGH_CATCH){
                    time+=clip==Motion.Clip.CROSS_PASS?Motion.CROSS_START:Motion.HIGH_START;
                    duration=Motion.duration(Motion.Clip.TRIAL);
                }
            }
            default -> {return null;}
        }
        return CLIPS[group][variant].sample(time/duration,right);
    }
    private HeirloomCapture(){}
}
