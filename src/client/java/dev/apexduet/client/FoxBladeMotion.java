package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;

/** Screen-space landmarks in a 320 x 180 frame. Positive depth is in front of the eye. */
public final class FoxBladeMotion {
    public enum Clip { IDLE, DRAW, INSPECT, SLASH_RIGHT, SLASH_LEFT, HEAVY, COMBO_FINISH, SHEATHE, REDRAW;
        boolean equip(){return this==DRAW||this==REDRAW;}
    }
    public static final float PIXEL=(float)(Math.tan(Math.toRadians(35))/90), SCALE=1.30f;
    record Aim(float tipU,float tipV,float palmDepth,float tipDepth,float bank,float gripU,float gripV) {}

    // Frames in the source recording are 1/30 s apart. Store independent landmarks
    // for the palm and the handle during the short open-palm flips.
    static Key k(int frame,int u,int v,int depth,int tipU,int tipV,int tipDepth,int bank,int arm,int tilt) {
        return g(frame,u,v,depth,tipU,tipV,tipDepth,bank,arm,tilt,u,v);
    }
    static Key g(int frame,int u,int v,int depth,int tipU,int tipV,int tipDepth,int bank,int arm,int tilt,int gripU,int gripV) {
        return new Key(frame,new float[]{u,v,.01f*depth,tipU,tipV,.01f*tipDepth,bank,arm,tilt,gripU,gripV});
    }
    record Key(int frame,float[] channels) {}
    static Key r(int f){return k(f,151,125,86,232,110,137,152,29,40);}
    static Key l(int f){return k(f,159,163,61,23,183,85,53,125,44);}

    static final class Track {
        final Key[] keys;
        final float[][] slope;
        Track(Key... keys){
            this.keys=keys; slope=new float[keys.length][11];
            for(int i=1;i<keys.length;i++){
                if(keys[i].frame<=keys[i-1].frame)throw new IllegalArgumentException("unordered fox frames");
            }
            for(int i=1;i<keys.length-1;i++){
                float before=keys[i].frame-keys[i-1].frame, after=keys[i+1].frame-keys[i].frame;
                for(int j=0;j<11;j++){
                    float a=(keys[i].channels[j]-keys[i-1].channels[j])/before;
                    float b=(keys[i+1].channels[j]-keys[i].channels[j])/after;
                    if(a*b>0)slope[i][j]=3*(before+after)/((before+2*after)/a+(2*before+after)/b);
                }
            }
        }
        Sample at(float seconds){
            float frame=seconds*30;
            int hi=keys.length-1,lo=0;
            if(hi==0||frame<=keys[0].frame)return new Sample(this,0,0,1,0,0,0);
            if(frame>=keys[hi].frame)return new Sample(this,hi,hi,1,0,0,0);
            while(hi-lo>1){int m=(hi+lo)>>>1;if(keys[m].frame<=frame)lo=m;else hi=m;}
            float dt=keys[hi].frame-keys[lo].frame, u=(frame-keys[lo].frame)/dt,v=1-u;
            return new Sample(this,lo,hi,(1+2*u)*v*v,(3-2*u)*u*u,u*v*v*dt,-u*u*v*dt);
        }
    }
    private record Sample(Track tr,int lo,int hi,float p,float q,float a,float b) {
        float c(int j){return p*tr.keys[lo].channels[j]+q*tr.keys[hi].channels[j]+a*tr.slope[lo][j]+b*tr.slope[hi][j];}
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
        Sample s=track(c,right).at(t);
        return new Aim(s.c(3),s.c(4),depth(s),s.c(5),s.c(6),s.c(9),s.c(10));
    }
    public static Pose pose(Clip c,boolean right,float t){
        Sample s=track(c,right).at(t);
        float d=depth(s);
        return new Pose((s.c(0)-160)*d*PIXEL,(90-s.c(1))*d*PIXEL,-d,s.c(7),s.c(8),0);
    }
    public static Pose blade(Clip clip,boolean right,float t){return FoxBladeTurn.at(right,aim(clip,right,t));}
    static Pose joined(Clip clip,boolean right,Pose from,float t){return join(clip,from,pose(clip,right,t),t,false);}
    static Pose bladeJoined(Clip clip,boolean right,Pose from,float t){return join(clip,from,blade(clip,right,t),t,true);}
    static float entryBlend(Clip c,float t){
        float d=switch(c){case SLASH_RIGHT,SLASH_LEFT,COMBO_FINISH->.055f;case HEAVY->.07f;case SHEATHE->.30f;default->.08f;};
        return t>=d?1:Motion.smooth(t/d);
    }
    private static Pose join(Clip clip,Pose from,Pose target,float t,boolean rigid){
        if(from==null)return target;
        float w=entryBlend(clip,t);
        return w>=1?target:rigid?Pose.mixShortest(from,target,w):Pose.mix(from,target,w);
    }
    private FoxBladeMotion(){}
}
