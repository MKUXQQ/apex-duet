package dev.apexduet.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Full-rate samples from the Grand Slam first-person skeleton, in camera space. */
final class GrandSlamRetail {
    static final int DRAW=0, HIT=1, INSPECT=2, MOVE=3;
    static final int IDLE=0, SPRINT=1, CROUCH=2, AIR=3, AIR_SPRINT=4,
            CROUCH_AIR=5, CROUCH_AIR_SPRINT=6, HOLSTER=7;
    private static final Track[][] TRACKS=load();

    private record Track(int frames,float fps,int stride,float[] values) {
        float duration(){ return (frames-1)/fps; }
        float frame(float time){ return Math.clamp(time*fps,0f,(float)(frames-1)); }
        Vector3f position(int row,int next,int col,float fraction){
            return new Vector3f(values[row+col],values[row+col+1],values[row+col+2])
                    .lerp(new Vector3f(values[next+col],values[next+col+1],values[next+col+2]),fraction);
        }
        Quaternionf rotation(int i){ return new Quaternionf(values[i],values[i+1],values[i+2],values[i+3]); }
        HeirloomCapture.Sample sample(float time,boolean prop){
            float frame=frame(time);
            int i=(int)frame,row=i*stride,next=Math.min(i+1,frames-1)*stride;
            int col=prop?13:6;
            float fraction=frame-i;
            return new HeirloomCapture.Sample(position(row,next,0,fraction),position(row,next,3,fraction),
                    position(row,next,col,fraction),rotation(row+col+3).slerp(rotation(next+col+3),fraction));
        }
    }
    private static Track[][] load(){
        int[] counts={11,12,6,8};
        Track[][] tracks=new Track[counts.length][];
        try(var input=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                GrandSlamRetail.class.getResourceAsStream("/assets/apexduet/animations/bat_retail.bin"))))){
            if(input.readInt()!=0x42525431)throw new IOException("Invalid Grand Slam animation header");
            for(int g=0;g<counts.length;g++){
                if(input.readInt()!=counts[g])throw new IOException("Grand Slam clip count in group "+g);
                tracks[g]=new Track[counts[g]];
                for(int j=0;j<tracks[g].length;j++){
                    int n=input.readInt();float fps=input.readFloat();int stride=input.readInt();
                    if(n<2||n>2000||!(fps>0&&fps<=240)||stride!=(g==INSPECT&&j==GrandSlamMotion.REFUEL?20:13))
                        throw new IOException("Invalid Grand Slam track "+g+"/"+j);
                    float[] data=new float[n*stride];
                    for(int i=0;i<data.length;i++)data[i]=input.readFloat();
                    tracks[g][j]=new Track(n,fps,stride,data);
                }
            }
            if(input.read()!=-1)throw new IOException("Unconsumed Grand Slam animation data");
        }catch(IOException e){throw new ExceptionInInitializerError(e);}
        return tracks;
    }
    static int count(int group){return TRACKS[group].length;}
    static float duration(int group,int style){return TRACKS[group][style].duration();}
    static HeirloomCapture.Sample sample(int group,int style,float time){
        Track track=TRACKS[group][style];
        if(group==MOVE&&style!=HOLSTER)time%=track.duration();
        return track.sample(time,false);
    }
    static GrandSlamMotion.Pose battery(float time){
        return TRACKS[INSPECT][GrandSlamMotion.REFUEL].sample(time,true).bat();
    }
    private static final class Props {
        static final Track[] tracks=loadProps();
        private static Track[] loadProps(){
            try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                    GrandSlamRetail.class.getResourceAsStream("/assets/apexduet/animations/bat_props_retail.bin"))))){
                if(in.readInt()!=0x42505231||in.readInt()!=6)throw new IOException("Invalid Grand Slam prop header");
                Track[] tracks=new Track[6];
                for(int j=0;j<tracks.length;j++){
                    int n=in.readInt();float fps=in.readFloat();
                    if(n<2||n>2000||fps<=0||fps>240)throw new IOException("Invalid Grand Slam prop track");
                    float[] values=new float[n*7];
                    for(int i=0;i<values.length;i++)values[i]=in.readFloat();
                    tracks[j]=new Track(n,fps,7,values);
                }
                if(in.read()!=-1)throw new IOException("Invalid Grand Slam prop tail");
                return tracks;
            }catch(IOException e){throw new ExceptionInInitializerError(e);}
        }
    }
    static GrandSlamMotion.Pose prop(int id,float time){
        Track track=Props.tracks[id];
        float frame=track.frame(time);int i=(int)frame,a=i*7,b=Math.min(i+1,track.frames-1)*7;
        float fraction=frame-i;Vector3f pos=track.position(a,b,0,fraction);
        return new GrandSlamMotion.Pose(pos.x,pos.y,pos.z,0,0,0,track.rotation(a+3).slerp(track.rotation(b+3),fraction));
    }
    private GrandSlamRetail(){}
}
