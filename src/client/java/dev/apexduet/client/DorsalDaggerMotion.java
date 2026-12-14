package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original CAST bone motion, exact official-model bind, and vanilla player arms only. */
public final class DorsalDaggerMotion {
    public enum Clip { IDLE, DRAW, INSPECT, SPIN, ATTACK, SHEATHE }
    public record Sample(Pose hand,Pose knife,Pose support,float unfold,float energy,float beam) {}

    // Native key times and units are retained in DANI v2 resources. The weapon pose
    // follows def_c_base, with the one exact official-model bind, not an idle pose fit.
    // 0 drawfirst; 1 sprinting_base; 2 draw; 3 draw3; 4 draw2; 5 draw_base;
    // 6 draw_sprinting; 7 draw_sprinting3; 8 draw_sprinting2.
    private static final NativeClip[] DRAWS=NativeClip.loadSet("draw",9);
    // 0 inspect_2_IP; 1 inspect_3; 2 inspect_beam.
    private static final NativeClip[] INSPECTIONS=NativeClip.loadSet("inspect",3);
    // 0/1/2 idle first/second/third; 3 jump; 4 door_01; 5 crouch;
    // 6/7/8 sprinting first/second/third.
    private static final NativeClip[] ATTACKS=NativeClip.loadSet("attack",9);
    // 0 standing spam; 1 reverse-grip spam_sprinting (also used while crouched).
    private static final NativeClip[] SPINS={NativeClip.load("dorsal_native_spin.bin"),
            NativeClip.load("dorsal_native_spin_sprint.bin")};
    private static final NativeClip[] SPIN_ENTRIES=NativeClip.loadSet("spin_enter",2);
    private static final NativeClip SHEATHE=NativeClip.load("dorsal_native_sheathe.bin");
    private static final NativeClip IDLE=NativeClip.load("dorsal_native_idle.bin");
    private static final NativeClip CROUCH=NativeClip.load("dorsal_native_crouch.bin");
    private static final NativeClip SPRINT=NativeClip.load("dorsal_native_sprint.bin");
    private static final int SKIN_BONES=11,SKIN_STRIDE=13,FLOATS_PER_FRAME=21+SKIN_BONES*SKIN_STRIDE;

    public static float duration(Clip clip,int variant) {
        return clip==Clip.IDLE?0:nativeClip(clip,variant).length();
    }

    public static float spinEntryDuration(int variant) {
        return SPIN_ENTRIES[Math.floorMod(variant,2)].length();
    }

    public static Sample spinEntry(int variant,float time) {
        return SPIN_ENTRIES[Math.floorMod(variant,2)].at(Math.max(0,time));
    }

    public static Matrix4f[] spinEntrySkin(int variant,float time) {
        SkinTransform[] value=SPIN_ENTRIES[Math.floorMod(variant,2)].skinAt(Math.max(0,time));
        Matrix4f[] result=new Matrix4f[SKIN_BONES];
        for(int i=0;i<result.length;i++)result[i]=value[i].matrix();
        return result;
    }

    /** crouch/sprint are continuous state weights; native carry tracks include their motion. */
    public static Sample sample(Clip clip,int variant,float time,float movement,float crouch,float sprint) {
        float t=Math.max(0,time);
        if(clip!=Clip.IDLE)return nativeClip(clip,variant).at(t);
        float low=clamp(crouch),run=clamp(sprint),total=low+run;
        Sample idle=IDLE.at(IDLE.loopTime(t));
        if(total<=0)return idle;
        // Full-weight crouch <-> sprint exchanges never insert the forward-grip idle.
        Sample reverse=blend(SPRINT.at(SPRINT.loopTime(t)),CROUCH.at(CROUCH.loopTime(t)),low/total);
        return total>=1?reverse:blend(idle,reverse,smooth(total));
    }

    /**
     * Local skin matrices for unscaled, handle-centred product rest vertices, before the
     * outer knife pose and FIRST_PERSON_SCALE. Fixed order: base, plate_04, plate_05,
     * l_jaw, l_teef, r_jaw, r_teef, plate_03, plate_02, plate_01, blade_slide.
     * D_j=G*A_j*inverse(B_j)*inverse(G), with A relative to animated def_c_base.
     * Returned matrices are independent values; callers may consume them freely.
     */
    public static Matrix4f[] skin(Clip clip,int variant,float time,float crouch,float sprint) {
        float t=Math.max(0,time);SkinTransform[] value;
        if(clip!=Clip.IDLE)value=nativeClip(clip,variant).skinAt(t);
        else {
            float low=clamp(crouch),run=clamp(sprint),total=low+run;
            value=IDLE.skinAt(IDLE.loopTime(t));
            if(total>0) {
                SkinTransform[] reverse=blend(SPRINT.skinAt(SPRINT.loopTime(t)),
                        CROUCH.skinAt(CROUCH.loopTime(t)),low/total);
                value=total>=1?reverse:blend(value,reverse,smooth(total));
            }
        }
        Matrix4f[] result=new Matrix4f[SKIN_BONES];
        for(int i=0;i<result.length;i++)result[i]=value[i].matrix();
        return result;
    }

    private static Sample blend(Sample a,Sample b,float u) {
        if(u<=0)return a;
        if(u>=1)return b;
        return new Sample(Pose.mixShortest(a.hand,b.hand,u),Pose.mixShortest(a.knife,b.knife,u),
                Pose.mixShortest(a.support,b.support,u),a.unfold+(b.unfold-a.unfold)*u,
                a.energy+(b.energy-a.energy)*u,a.beam+(b.beam-a.beam)*u);
    }

    private static SkinTransform[] blend(SkinTransform[] a,SkinTransform[] b,float u) {
        if(u<=0)return a;
        if(u>=1)return b;
        SkinTransform[] result=new SkinTransform[SKIN_BONES];
        for(int i=0;i<result.length;i++)result[i]=a[i].blend(b[i],u);
        return result;
    }

    private static NativeClip nativeClip(Clip clip,int variant) {
        return switch(clip) {
            case DRAW -> DRAWS[Math.floorMod(variant,DRAWS.length)];
            case INSPECT -> INSPECTIONS[Math.floorMod(variant,INSPECTIONS.length)];
            case ATTACK -> ATTACKS[Math.floorMod(variant,ATTACKS.length)];
            case SPIN -> SPINS[Math.floorMod(variant,SPINS.length)];
            case SHEATHE -> SHEATHE;
            case IDLE -> throw new IllegalArgumentException("idle has no finite native clip");
        };
    }

    // Polar rotation + symmetric stretch retains source nonuniform plate/slide scale
    // and shear at native keys. Rotations use SLERP; position/stretch use continuous LERP.
    private record SkinTransform(float x,float y,float z,Quaternionf rotation,
                                 float xx,float yy,float zz,float xy,float xz,float yz) {
        Matrix4f matrix() {
            Matrix4f stretch=new Matrix4f(xx,xy,xz,0, xy,yy,yz,0, xz,yz,zz,0, 0,0,0,1);
            return new Matrix4f().translation(x,y,z).rotate(rotation).mul(stretch);
        }
        SkinTransform blend(SkinTransform b,float u) {
            return new SkinTransform(lerp(x,b.x,u),lerp(y,b.y,u),lerp(z,b.z,u),
                    new Quaternionf(rotation).slerp(b.rotation,u),lerp(xx,b.xx,u),
                    lerp(yy,b.yy,u),lerp(zz,b.zz,u),lerp(xy,b.xy,u),lerp(xz,b.xz,u),lerp(yz,b.yz,u));
        }
    }

    /** 16-byte header; each original key has 3*7 body floats + 11*13 local skin floats. */
    private static final class NativeClip {
        private final float fps;
        private final float[][] frames;
        private NativeClip(float fps,float[][] frames){this.fps=fps;this.frames=frames;}
        static NativeClip[] loadSet(String group,int count) {
            NativeClip[] result=new NativeClip[count];
            for(int i=0;i<count;i++)result[i]=load("dorsal_native_"+group+"_"+i+".bin");
            return result;
        }
        static NativeClip load(String name) {
            String path="/assets/apexduet/animations/"+name;
            try(var stream=DorsalDaggerMotion.class.getResourceAsStream(path)) {
                if(stream==null)throw new java.io.IOException("missing native dorsal motion "+path);
                var in=new java.io.DataInputStream(stream);
                if(in.readInt()!=0x44414E49||in.readInt()!=2)throw new java.io.IOException("invalid native dorsal motion header");
                float fps=in.readFloat();int count=in.readInt();
                if(!Float.isFinite(fps)||fps<=0||fps>240||count<2||count>12000)throw new java.io.IOException("invalid native dorsal motion dimensions");
                float[][] frames=new float[count][FLOATS_PER_FRAME];
                for(float[] frame:frames) {
                    for(int i=0;i<frame.length;i++) {
                        frame[i]=in.readFloat();
                        if(!Float.isFinite(frame[i]))throw new java.io.IOException("nonfinite native dorsal motion");
                    }
                    for(int o:new int[]{3,10,17})validateRotation(frame,o);
                    for(int j=0;j<SKIN_BONES;j++)validateRotation(frame,21+j*SKIN_STRIDE+3);
                }
                if(in.read()!=-1)throw new java.io.IOException("trailing native dorsal motion data");
                return new NativeClip(fps,frames);
            }catch(java.io.IOException error){throw new IllegalStateException("Cannot load official dorsal motion",error);}
        }
        private static void validateRotation(float[] frame,int offset)throws java.io.IOException {
            float norm=0;for(int j=0;j<4;j++)norm+=frame[offset+j]*frame[offset+j];
            if(Math.abs(norm-1)>.001f)throw new java.io.IOException("nonunit native dorsal rotation");
        }
        float length(){return (frames.length-1)/fps;}
        float loopTime(float time) {
            // Original carry clips include their closing key; no extra one-frame hold.
            return (time%length()+length())%length();
        }
        Sample at(float time) {
            float frame=Math.clamp(time*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            return new Sample(pose(frames[lo],frames[hi],0,u),pose(frames[lo],frames[hi],7,u),
                    pose(frames[lo],frames[hi],14,u),0,.22f,0);
        }
        SkinTransform[] skinAt(float time) {
            float frame=Math.clamp(time*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            SkinTransform[] result=new SkinTransform[SKIN_BONES];float[] a=frames[lo],b=frames[hi];
            for(int j=0;j<result.length;j++) {
                int o=21+j*SKIN_STRIDE;
                result[j]=new SkinTransform(lerp(a[o],b[o],u),lerp(a[o+1],b[o+1],u),lerp(a[o+2],b[o+2],u),
                        rotation(a,b,o,u),lerp(a[o+7],b[o+7],u),lerp(a[o+8],b[o+8],u),
                        lerp(a[o+9],b[o+9],u),lerp(a[o+10],b[o+10],u),lerp(a[o+11],b[o+11],u),lerp(a[o+12],b[o+12],u));
            }
            return result;
        }
        private static Pose pose(float[] a,float[] b,int o,float u) {
            var e=rotation(a,b,o,u).getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            return new Pose(lerp(a[o],b[o],u),lerp(a[o+1],b[o+1],u),lerp(a[o+2],b[o+2],u),e.z,e.y,e.x);
        }
        private static Quaternionf rotation(float[] a,float[] b,int o,float u) {
            return new Quaternionf(a[o+3],a[o+4],a[o+5],a[o+6]).normalize()
                    .slerp(new Quaternionf(b[o+3],b[o+4],b[o+5],b[o+6]).normalize(),u);
        }
    }
    private static float lerp(float a,float b,float u){return a+(b-a)*u;}
    private static float clamp(float f){return Math.clamp(f,0,1);}
    private static float smooth(float f){float u=clamp(f);return u*u*(3-2*u);}
    private DorsalDaggerMotion() {}
}
