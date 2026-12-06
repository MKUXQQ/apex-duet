package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Screen-space landmarks in a 320 x 180 frame. Positive depth is in front of the eye. */
public final class FoxBladeMotion {
    public enum Clip { IDLE, DRAW, INSPECT, SLASH_RIGHT, SLASH_LEFT, HEAVY, COMBO_FINISH, SHEATHE, REDRAW;
        boolean equip(){return this==DRAW||this==REDRAW;}
    }
    public static final float PIXEL=(float)(Math.tan(Math.toRadians(35))/90), SCALE=1.30f;
    record Aim(float tipU,float tipV,float palmDepth,float tipDepth,float bank,float gripU,float gripV) {}

    // Frame coordinates use 30 Hz units; fractional values preserve faster reference samples.
    // Store independent palm and handle landmarks during the short open-palm flips.
    static Key k(float frame,float u,float v,float depth,float tipU,float tipV,float tipDepth,float bank,float arm,float tilt) {
        return g(frame,u,v,depth,tipU,tipV,tipDepth,bank,arm,tilt,u,v);
    }
    static Key g(float frame,float u,float v,float depth,float tipU,float tipV,float tipDepth,float bank,float arm,float tilt,float gripU,float gripV) {
        return new Key(frame,new float[]{u,v,.01f*depth,tipU,tipV,.01f*tipDepth,bank,arm,tilt,gripU,gripV,0});
    }
    static Key wrist(Key key,float roll) {
        float[] channels=java.util.Arrays.copyOf(key.channels,12);
        channels[11]=roll;
        return new Key(key.frame,channels);
    }
    record Key(float frame,float[] channels) {}
    static Key r(int f){return k(f,151,125,86,232,110,137,152,29,40);}
    static Key l(int f){return k(f,159,163,61,23,183,85,53,125,44);}

    static final class Track {
        final Key[] keys;
        final float[][] slope;
        private final float[][] orientation,frameSlope;
        private final Quaternionf[] outgoing,incoming;
        Track(Key... keys){
            this.keys=new Key[keys.length]; slope=new float[keys.length][12];
            for(int i=0;i<keys.length;i++){
                float[] channels=keys[i].channels.clone();
                // A traced bank can cross the +/-180 seam without adding another physical turn.
                if(i>0){
                    float previous=this.keys[i-1].channels[6];
                    channels[6]=previous+(float)Math.IEEEremainder(channels[6]-previous,360);
                    float priorWrist=this.keys[i-1].channels[11];
                    channels[11]=priorWrist+(float)Math.IEEEremainder(channels[11]-priorWrist,360);
                }
                this.keys[i]=new Key(keys[i].frame,channels);
            }
            keys=this.keys;
            for(int i=1;i<keys.length;i++){
                if(keys[i].frame<=keys[i-1].frame)throw new IllegalArgumentException("unordered fox frames");
            }
            for(int i=1;i<keys.length-1;i++){
                float before=keys[i].frame-keys[i-1].frame, after=keys[i+1].frame-keys[i].frame;
                for(int j=0;j<12;j++){
                    float a=(keys[i].channels[j]-keys[i-1].channels[j])/before;
                    float b=(keys[i+1].channels[j]-keys[i].channels[j])/after;
                    if(a*b>0)slope[i][j]=3*(before+after)/((before+2*after)/a+(2*before+after)/b);
                }
            }
            orientation=new float[keys.length][4]; frameSlope=new float[keys.length][4];
            for(int i=0;i<keys.length;i++){
                var q=FoxBladeTurn.frame(aim(new Sample(this,i,i,1,0,0,0,0)));
                orientation[i]=new float[]{q.x,q.y,q.z,q.w};
                if(i>0){
                    float dot=0;
                    for(int j=0;j<4;j++)dot+=orientation[i-1][j]*orientation[i][j];
                    if(dot<0)for(int j=0;j<4;j++)orientation[i][j]=-orientation[i][j];
                }
            }
            // A shared tangent keeps roll continuous through landmarks; explicit holds remain still.
            for(int i=1;i<keys.length-1;i++){
                float before=keys[i].frame-keys[i-1].frame,after=keys[i+1].frame-keys[i].frame;
                float prior=0,next=0;
                for(int j=0;j<4;j++){
                    float a=orientation[i][j]-orientation[i-1][j],b=orientation[i+1][j]-orientation[i][j];
                    prior+=a*a;next+=b*b;
                    frameSlope[i][j]=(a*after/before+b*before/after)/(before+after);
                }
                if(prior<1e-10f||next<1e-10f){
                    for(int j=0;j<4;j++)frameSlope[i][j]=0;
                }else{
                    float radial=0;
                    for(int j=0;j<4;j++)radial+=frameSlope[i][j]*orientation[i][j];
                    for(int j=0;j<4;j++)frameSlope[i][j]-=radial*orientation[i][j];
                }
            }
            outgoing=new Quaternionf[keys.length];incoming=new Quaternionf[keys.length];
            for(int i=0;i<keys.length;i++){
                outgoing[i]=control(i,i+1<keys.length?keys[i+1].frame-keys[i].frame:0);
                incoming[i]=control(i,i>0?keys[i-1].frame-keys[i].frame:0);
            }
        }
        private Quaternionf control(int i,float span){
            var q=new Quaternionf(orientation[i][0],orientation[i][1],orientation[i][2],orientation[i][3]);
            var v=new Quaternionf(q).conjugate().mul(new Quaternionf(
                    frameSlope[i][0],frameSlope[i][1],frameSlope[i][2],frameSlope[i][3]));
            float speed=(float)Math.sqrt(v.x*v.x+v.y*v.y+v.z*v.z);
            return speed<1e-8f?q:q.rotateAxis(2*speed*span/3,v.x/speed,v.y/speed,v.z/speed);
        }
        Sample at(float seconds){
            float frame=seconds*30;
            int hi=keys.length-1,lo=0;
            if(hi==0||frame<=keys[0].frame)return new Sample(this,0,0,1,0,0,0,0);
            if(frame>=keys[hi].frame)return new Sample(this,hi,hi,1,0,0,0,0);
            while(hi-lo>1){int m=(hi+lo)>>>1;if(keys[m].frame<=frame)lo=m;else hi=m;}
            float dt=keys[hi].frame-keys[lo].frame, u=(frame-keys[lo].frame)/dt,v=1-u;
            return new Sample(this,lo,hi,(1+2*u)*v*v,(3-2*u)*u*u,u*v*v*dt,-u*u*v*dt,u);
        }
    }
    private record Sample(Track tr,int lo,int hi,float p,float q,float a,float b,float u) {
        float c(int j){return p*tr.keys[lo].channels[j]+q*tr.keys[hi].channels[j]+a*tr.slope[lo][j]+b*tr.slope[hi][j];}
        Quaternionf frame(){
            float[] l=tr.orientation[lo],r=tr.orientation[hi];
            var left=new Quaternionf(l[0],l[1],l[2],l[3]);
            if(lo==hi)return left;
            // Spherical Bezier avoids normalized cubic speed spikes on near-half-turn segments.
            var x=left.slerp(tr.outgoing[lo],u);
            var y=new Quaternionf(tr.outgoing[lo]).slerp(tr.incoming[hi],u);
            var z=new Quaternionf(tr.incoming[hi]).slerp(new Quaternionf(r[0],r[1],r[2],r[3]),u);
            return x.slerp(y,u).slerp(y.slerp(z,u),u);
        }
    }
    private static Track track(Clip c,boolean right){return FoxBladeFrames.clip(c,right);}
    public static float duration(Clip c){
        Track tr=track(c,true);
        return tr.keys[tr.keys.length-1].frame/30f;
    }
    // A fast strike can span more pixels than a rigid blade can subtend at the estimated depth.
    // Move the palm and grip together along their rays just enough to reach the filmed tip.
    private static float depth(Sample s){
        float gx=(s.c(9)-160)*PIXEL,gy=(90-s.c(10))*PIXEL;
        float x=(s.c(3)-160)*PIXEL,y=(90-s.c(4))*PIXEL;
        float dot=gx*x+gy*y+1,perp2=gx*gx+gy*gy+1-dot*dot/(x*x+y*y+1);
        return Math.min(s.c(2),FoxBladeTurn.LENGTH/(float)Math.sqrt(Math.max(1e-8f,perp2)));
    }
    static Aim aim(Clip c,boolean right,float t){
        return aim(track(c,right).at(t));
    }
    private static Aim aim(Sample s){
        return new Aim(s.c(3),s.c(4),depth(s),s.c(5),s.c(6),s.c(9),s.c(10));
    }
    public static Pose pose(Clip c,boolean right,float t){
        Sample s=track(c,right).at(t);
        float d=depth(s);
        return new Pose((s.c(0)-160)*d*PIXEL,(90-s.c(1))*d*PIXEL,-d,s.c(7),s.c(8),s.c(11));
    }
    public static Pose blade(Clip clip,boolean right,float t){
        Sample s=track(clip,right).at(t);
        return FoxBladeTurn.at(right,aim(s),s.frame());
    }
    static Pose joined(Clip clip,boolean right,Pose from,float t){
        Pose target=pose(clip,right,t);
        if(from==null||entryBlend(clip,t)>=1)return target;
        return join(clip,entryOffset(from,pose(clip,right,0),false),target,t,false);
    }
    static Pose bladeJoined(Clip clip,boolean right,Pose from,float t){
        Pose target=blade(clip,right,t);
        if(from==null||entryBlend(clip,t)>=1)return target;
        return join(clip,entryOffset(from,blade(clip,right,0),true),target,t,true);
    }
    static float entryBlend(Clip c,float t){
        float d=switch(c){case SLASH_RIGHT,SLASH_LEFT,COMBO_FINISH->.055f;case HEAVY->.07f;case SHEATHE->.30f;default->.08f;};
        return t>=d?1:Motion.smooth(t/d);
    }
    private static Pose join(Clip clip,Pose from,Pose target,float t,boolean rigid){
        if(from==null)return target;
        float w=1-entryBlend(clip,t);
        if(w<=0)return target;
        // Fade the entry mismatch, not the recorded motion itself; matching starts need no extra ease-in.
        if(!rigid)return target.shift(from.x()*w,from.y()*w,from.z()*w,
                from.angle()*w,from.pitch()*w,from.roll()*w);
        var e=new Quaternionf().slerp(from.rotation(),w).mul(target.rotation())
                .getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
        return new Pose(target.x()+from.x()*w,target.y()+from.y()*w,target.z()+from.z()*w,e.z,e.y,e.x);
    }
    private static Pose entryOffset(Pose from,Pose start,boolean rigid){
        if(rigid){
            var e=from.rotation().mul(start.rotation().conjugate())
                    .getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            return new Pose(from.x()-start.x(),from.y()-start.y(),from.z()-start.z(),e.z,e.y,e.x);
        }
        return new Pose(from.x()-start.x(),from.y()-start.y(),from.z()-start.z(),
                (float)Math.IEEEremainder(from.angle()-start.angle(),360),
                (float)Math.IEEEremainder(from.pitch()-start.pitch(),360),
                (float)Math.IEEEremainder(from.roll()-start.roll(),360));
    }
    private FoxBladeMotion(){}
}
