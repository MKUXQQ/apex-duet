package dev.apexduet.client;

import java.util.random.RandomGenerator;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Motion {
    public enum Clip {
        REST, LOOK, TRIAL, TOAST, SUSHI_FRONT, INSPECT_SPIN, SPRINT_SPIN, PALM_SPIN, CROSS_PASS, HIGH_CATCH,
        GRAND_SLAM_INSPECT, DUET_RETAIL_INSPECT, DRAW, STRIKE
    }

    public record Pose(float x,float y,float z,float angle,float pitch,float roll) {
        public Pose shift(float x,float y,float z,float angle,float pitch,float roll) {
            return new Pose(this.x+x,this.y+y,this.z+z,this.angle+angle,this.pitch+pitch,this.roll+roll);
        }
        static Pose mix(Pose a,Pose b,float f) {
            return a.shift((b.x-a.x)*f,(b.y-a.y)*f,(b.z-a.z)*f,(b.angle-a.angle)*f,
                    (b.pitch-a.pitch)*f,(b.roll-a.roll)*f);
        }
        static Pose mixShortest(Pose a,Pose b,float f) {
            if(f<=0)return a;
            if(f>=1)return b;
            var e=a.rotation().slerp(b.rotation(),f).getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            return new Pose(a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f,a.z+(b.z-a.z)*f,e.z,e.y,e.x);
        }
        // Fade out the difference at the cut. The target may turn through 180 degrees
        // during the blend, so choose the quaternion hemisphere only at the cut.
        Pose enterFrom(Pose previous, Pose start, float weight) {
            if (weight <= 0) return previous;
            if (weight >= 1) return this;
            float dx=previous.x-start.x, dy=previous.y-start.y, dz=previous.z-start.z;
            float follow=smooth((dx*dx+dy*dy+dz*dz)/.045f);
            float u=1-weight;
            var delta=previous.rotation().mul(start.rotation().conjugate());
            var q=new Quaternionf().slerp(delta,u).mul(rotation());
            var e=q.getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            return new Pose(x+u*(dx+(start.x-x)*follow),y+u*(dy+(start.y-y)*follow),
                    z+u*(dz+(start.z-z)*follow),e.z,e.y,e.x);
        }
        Quaternionf rotation(){
            float rad=(float)Math.PI/180;
            return new Quaternionf().rotationZYX(angle*rad,pitch*rad,roll*rad);
        }
    }

    public static final Pose R=new Pose(.356f,-.333f,-.68f,159,-11,-22);
    public static final Pose L=new Pose(-.373f,-.378f,-.65f,10,-6,15);
    static final Pose RUN_R=new Pose(.785f,.25f,-.70f,185,69,127);
    static final Pose RUN_L=new Pose(-.074f,-.343f,-.71f,178,20,149);
    static final Pose LOW_R=new Pose(.12f,-.40f,-.67f,119,73,-42);
    static final Pose LOW_L=new Pose(-.13f,-.39f,-.65f,46,68,133);
    static final float BLADE_SCALE=.91f;
    static final float TIP_X=.978835f, TIP_Y=-.013629f, TIP_Z=.000606f;

    private static final Clip[] INSPECTIONS={Clip.LOOK,Clip.TRIAL,Clip.TOAST,Clip.SUSHI_FRONT,
            Clip.INSPECT_SPIN,Clip.SPRINT_SPIN,Clip.PALM_SPIN,Clip.CROSS_PASS,Clip.HIGH_CATCH};
    private static final int[] DRAW_POOL={1,2,3,4,4,4,4,4,4,5,6,7,8};
    private static final float[] DRAW_SECONDS={3.03f,1.13f,.92f,1.27f,1.18f,.81f,1.01f,1.25f,1.28f};
    private static final float[] STRIKE_SECONDS={1.12f,1.21f,1.15f,1.24f,1.11f,1.17f,1.06f,1.17f,1.13f,1.07f};
    static final float DRAW_RECOVERY=.22f;
    static final float CROSS_START=5.60f,HIGH_START=10.38f;

    static final class InspectBag {
        private final Clip[] order=INSPECTIONS.clone();
        private int next=order.length;
        private Clip previous;
        Clip pick(RandomGenerator rng){
            if(next==order.length){
                for(int i=order.length-1;i>0;i--)swap(i,rng.nextInt(i+1));
                if(order[0]==previous)swap(0,1+rng.nextInt(order.length-1));
                next=0;
            }
            return previous=order[next++];
        }
        private void swap(int a,int b){Clip old=order[a];order[a]=order[b];order[b]=old;}
    }
    public static int drawStyle(RandomGenerator rng,boolean airborne){
        return airborne?0:DRAW_POOL[rng.nextInt(DRAW_POOL.length)];
    }

    public static float duration(Clip clip){return duration(clip,0);}
    public static float duration(Clip clip,int style) {
        return switch(clip){
            case LOOK->11.05f;case TRIAL->13.05f;case TOAST->9.53f;case SUSHI_FRONT->2.16f;
            case INSPECT_SPIN->1.15f;case SPRINT_SPIN->1.12f;case PALM_SPIN->1.46f;
            case CROSS_PASS->2.82f;case HIGH_CATCH->2.54f;
            case DRAW->DRAW_SECONDS[style];case STRIKE->STRIKE_SECONDS[style];
            case GRAND_SLAM_INSPECT->GrandSlamMotion.duration(style);case REST->0;
            case DUET_RETAIL_INSPECT->DuetRetailInspect.duration(style);
        };
    }

    static float smooth(float value) {
        float f=Math.clamp(value,0f,1f);return f*f*(3f-2f*f);
    }
    static Pose anchor(Clip clip,boolean right,int style) {
        if(clip==Clip.SPRINT_SPIN||clip==Clip.DRAW&&style>=5||clip==Clip.STRIKE&&style>=6&&style<=8)
            return right?RUN_R:RUN_L;
        if(clip==Clip.SUSHI_FRONT||clip==Clip.INSPECT_SPIN||clip==Clip.STRIKE&&style==5)
            return right?LOW_R:LOW_L;
        return right?R:L;
    }
    public static Pose pose(Clip clip,boolean right,float time,int style) {
        return switch(clip){
            case LOOK,TRIAL,TOAST,SUSHI_FRONT,INSPECT_SPIN,SPRINT_SPIN,PALM_SPIN->
                    BladeInspection.forClip(clip,right).at(time);
            case CROSS_PASS,HIGH_CATCH->
                    BladeInspection.forClip(Clip.TRIAL,right).at(time+(clip==Clip.CROSS_PASS?CROSS_START:HIGH_START));
            case DRAW->BladeHandling.draw(right,style).at(time/DRAW_SECONDS[style]);
            case STRIKE->BladeHandling.strike(right,style).at(time/STRIKE_SECONDS[style]);
            default->right?R:L;
        };
    }

    // Wrist and prop have separate tracks: the hand catches at the same grip after a complete turn.
    private static Pose flip(Pose wrist,float time,float from,float to,float dx,float height,
            float dz,float angle,float roll) {
        if(time<=from||time>=to)return wrist;
        float u=(time-from)/(to-from),s=(float)Math.sin(Math.PI*u),arc=s*s;
        float phase=u*u*(3f-2f*u),spin=angle*phase,tilt=10*arc;
        double a=Math.toRadians(wrist.angle()),b=Math.toRadians(wrist.pitch());
        double nextA=Math.toRadians(wrist.angle()+spin),nextB=Math.toRadians(wrist.pitch()+tilt);
        float pivot=.21f*BLADE_SCALE*arc;
        return wrist.shift(dx*arc+pivot*(float)(Math.cos(a)*Math.cos(b)-Math.cos(nextA)*Math.cos(nextB)),
                height*arc+pivot*(float)(Math.sin(a)*Math.cos(b)-Math.sin(nextA)*Math.cos(nextB)),
                dz*arc+pivot*(float)(Math.sin(nextB)-Math.sin(b)),spin,tilt,roll*phase);
    }
    public static Pose bladePose(Clip clip,boolean right,float time,int style,Pose wrist){
        if(clip==Clip.SPRINT_SPIN&&!right)
            return pivot(wrist,time,.09f,.90f,-720);
        if(clip==Clip.INSPECT_SPIN){
            return right?pivot(wrist,time,.23f,.83f,360):pivot(wrist,time,.11f,.74f,-360);
        }
        if(clip==Clip.PALM_SPIN&&!right)
            return pivot(wrist,time,.18f,1.09f,-360);
        if(clip==Clip.TRIAL||clip==Clip.HIGH_CATCH){
            if(clip==Clip.HIGH_CATCH)time+=HIGH_START;
            if(right)return flip(wrist,time,11.23f,11.87f,.08f,.50f,-.05f,360,0);
            return flip(wrist,time,10.64f,11.31f,-.07f,.48f,-.04f,-360,0);
        }
        if(clip==Clip.DRAW){
            float u=time/DRAW_SECONDS[style];
            if(style==0)
                return right?flip(wrist,u,.28f,.55f,.10f,.20f,-.055f,-360,0):
                        flip(wrist,u,.36f,.66f,-.07f,.23f,-.05f,360,0);
            if(style==3&&right)return flip(wrist,u,.15f,.65f,-.14f,.57f,-.08f,360,0);
            if(style==4)return right?flip(wrist,u,.11f,.74f,-.10f,.41f,-.06f,-360,0):
                    flip(wrist,u,.14f,.77f,.13f,.42f,-.05f,360,0);
            if(style==7&&right)return flip(wrist,u,.17f,.71f,-.13f,.51f,-.06f,-360,0);
        }
        return wrist;
    }
    private static Pose pivot(Pose wrist,float time,float from,float to,float angle){
        if(time<=from||time>=to)return wrist;
        return wrist.shift(0,0,0,angle*smooth((time-from)/(to-from)),0,0);
    }

    public static boolean hasTrail(Clip clip){
        return clip!=Clip.REST&&clip!=Clip.SUSHI_FRONT&&clip!=Clip.GRAND_SLAM_INSPECT;
    }
    static Vector3f bladePoint(Pose p,float x,float y,float z,Vector3f out) {
        float rad=(float)(Math.PI/180);
        return out.set(x*BLADE_SCALE,y*BLADE_SCALE,z*BLADE_SCALE)
                .rotateX(rad*p.roll()).rotateY(rad*p.pitch()).rotateZ(rad*p.angle()).add(p.x(),p.y(),p.z());
    }
    public static Vector3f bladePoint(Pose pose,float x,float y){return bladePoint(pose,x,y,0,new Vector3f());}

    record Key(float time,Pose pose) {}
    static Key key(double time,Pose p){return new Key((float)time,p);}
    static Key k(double time,double x,double y,double z,double a,double p,double r){
        return key(time,new Pose((float)x,(float)y,(float)z,(float)a,(float)p,(float)r));
    }
    static Track track(Key... keys){return new Track(keys);}
    static final class Track {
        private final float[] times;
        private final float[][] values,slopes;
        Track(Key[] keys) {
            int n=keys.length;
            times=new float[n];values=new float[n][];slopes=new float[n][6];
            for(int i=0;i<n;i++){
                Pose p=keys[i].pose;
                times[i]=keys[i].time;
                values[i]=new float[]{p.x,p.y,p.z,p.angle,p.pitch,p.roll};
                if(i>0)for(int axis=3;axis<6;axis++){
                    float now=values[i][axis];
                    values[i][axis]=now+360*Math.round((values[i-1][axis]-now)/360);
                }
            }
            // Monotone Hermite interpolation keeps holds still and passes through successive swings smoothly.
            for(int i=1;i<n-1;i++)for(int axis=0;axis<6;axis++){
                float before=times[i]-times[i-1],after=times[i+1]-times[i];
                float a=(values[i][axis]-values[i-1][axis])/before;
                float b=(values[i+1][axis]-values[i][axis])/after;
                if(a*b>0)slopes[i][axis]=3*(before+after)/((before+2*after)/a+(2*before+after)/b);
            }
        }
        Pose at(float time) {
            int last=times.length-1;
            if(time<=times[0])return row(values[0]);
            if(time>=times[last])return row(values[last]);
            int lo=0,hi=last;
            while(hi-lo>1){int m=(lo+hi)>>>1;if(times[m]<=time)lo=m;else hi=m;}
            float dt=times[hi]-times[lo],u=(time-times[lo])/dt,v=1-u;
            float a=(1+2*u)*v*v,b=(3-2*u)*u*u,c=u*v*v*dt,d=-u*u*v*dt;
            float[] p=values[lo],q=values[hi],lp=slopes[lo],lq=slopes[hi];
            return new Pose(a*p[0]+b*q[0]+c*lp[0]+d*lq[0],a*p[1]+b*q[1]+c*lp[1]+d*lq[1],
                    a*p[2]+b*q[2]+c*lp[2]+d*lq[2],a*p[3]+b*q[3]+c*lp[3]+d*lq[3],
                    a*p[4]+b*q[4]+c*lp[4]+d*lq[4],a*p[5]+b*q[5]+c*lp[5]+d*lq[5]);
        }
        private static Pose row(float[] p){return new Pose(p[0],p[1],p[2],p[3],p[4],p[5]);}
    }
}
