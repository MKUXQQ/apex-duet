package dev.apexduet.client;

import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class GrandSlamMotion {
    static final float SCALE = 1.90f, GRIP_Y = 5f / 48f;
    static final int LOOK = 0, THERMITE = 1, FLYER = 2, REFUEL = 3, CARDS = 4, HEAVY_FLYER = 5;
    static final Pose REST = new Pose(.37f, -.32f, -.81f, 78, -24, 14);
    static final Pose RUN = new Pose(.035f, -.32f, -.79f, -86, -28, 158);
    static final Pose CROUCH = new Pose(.19f, -.35f, -.74f, 62, -31, -72);
    private static final float RAD = (float) Math.PI / 180f;

    record Pose(float x, float y, float z, float angle, float depth, float twist, Quaternionf basis) {
        Pose(float x,float y,float z,float angle,float depth,float twist) {
            this(x,y,z,angle,depth,twist,null);
        }
        Vector3f grip() { return new Vector3f(x, y, z); }
        Quaternionf rotation() {
            return basis!=null?new Quaternionf(basis):
                    new Quaternionf().rotateZ(angle*RAD).rotateX(depth*RAD).rotateY(twist*RAD);
        }
        Pose mix(Pose b, float f) {
            if(f<=0)return this;
            if(f>=1)return b;
            return new Pose(x+(b.x-x)*f,y+(b.y-y)*f,z+(b.z-z)*f,
                    angle+arc(b.angle-angle)*f,depth+arc(b.depth-depth)*f,twist+arc(b.twist-twist)*f,
                    basis==null&&b.basis==null?null:rotation().slerp(b.rotation(),f));
        }
        Pose shift(float dx,float dy,float dz,float da,float dd,float dt) {
            return new Pose(x+dx,y+dy,z+dz,angle+da,depth+dd,twist+dt);
        }
    }
    private static float arc(float angle) { return angle-360f*(float)Math.floor((angle+180f)/360f); }
    static float ease(float a,float b,float t) {
        float u=Math.clamp((t-a)/(b-a),0f,1f);
        return u*u*(3-2*u);
    }
    static float window(float a,float b,float c,float d,float t) { return ease(a,b,t)*(1-ease(c,d,t)); }

    // Camera-space wrist, then the direction of the long axis and independent axial twist.
    // Monotone Hermite tangents keep a continuous catch velocity without overshooting the hand.
    static final class Track {
        final float[] v, m;
        final float duration;
        Track(double... keys) {
            v=new float[keys.length]; m=new float[keys.length];
            for(int i=0;i<keys.length;i++)v[i]=(float)keys[i];
            duration=v[v.length-7];
            for(int i=7;i<v.length-7;i+=7){
                float h0=v[i]-v[i-7],h1=v[i+7]-v[i];
                for(int j=1;j<=6;j++){
                    float a=(v[i+j]-v[i-7+j])/h0,b=(v[i+7+j]-v[i+j])/h1;
                    if(a*b>0)m[i+j]=3*(h1+h0)/((2*h1+h0)/a+(h1+2*h0)/b);
                }
            }
        }
        private float channel(int i,int j,float h,float u,float u2) {
            float a=v[i+j],b=v[i+7+j];
            return a+(b-a)*u2*(3-2*u)+h*u*(1-u)*((1-u)*m[i+j]-u*m[i+7+j]);
        }
        Pose at(float time) {
            if (v.length < 14) return REST;
            int i=0;
            while(i+14<v.length && time>v[i+7])i+=7;
            float h=v[i+7]-v[i],u=Math.clamp((time-v[i])/h,0f,1f),u2=u*u;
            return new Pose(channel(i,1,h,u,u2),channel(i,2,h,u,u2),channel(i,3,h,u,u2),
                    channel(i,4,h,u,u2),channel(i,5,h,u,u2),channel(i,6,h,u,u2));
        }
    }
    static Track track(double... keys) { return new Track(keys); }
    private static final int[] INSPECT_ORDER=new int[6];
    private static int orderCursor=INSPECT_ORDER.length, previous=-1;
    static int pickInspect(Random random,boolean sprinting,boolean crouching) {
        if(orderCursor==INSPECT_ORDER.length){
            for(int i=0;i<INSPECT_ORDER.length;i++)INSPECT_ORDER[i]=i;
            for(int i=INSPECT_ORDER.length-1;i>0;i--){
                int j=random.nextInt(i+1), a=INSPECT_ORDER[i];
                INSPECT_ORDER[i]=INSPECT_ORDER[j];INSPECT_ORDER[j]=a;
            }
            if(INSPECT_ORDER[0]==previous){
                int j=1+random.nextInt(INSPECT_ORDER.length-1);
                INSPECT_ORDER[0]=INSPECT_ORDER[j];INSPECT_ORDER[j]=previous;
            }
            orderCursor=0;
        }
        return previous=INSPECT_ORDER[orderCursor++];
    }
    static float duration(int variant) {
        return GrandSlamRetail.duration(GrandSlamRetail.INSPECT,variant);
    }
    private GrandSlamMotion() {}
}
