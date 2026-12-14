package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;
import dev.apexduet.client.SerpentStingMotion.Clip;
import dev.apexduet.client.SerpentStingMotion.Sample;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original HookSword key times and bind-local weapon deformation; vanilla player arms only. */
public final class SerpentStingNative {
    private static final int SKIN_BONES=5,SKIN_STRIDE=13,FLOATS_PER_FRAME=21+SKIN_BONES*SKIN_STRIDE;
    private static final NativeClip[] DRAWS=NativeClip.loadSet("draw",9);
    private static final NativeClip[] INSPECTIONS=NativeClip.loadSet("inspect",4);
    private static final NativeClip[] ATTACKS=NativeClip.loadSet("attack",11);
    // Source 0: crouch -> idle (.766667s); source 1: idle -> crouch (.900000s).
    // Each is finite. Their original knife/right-palm endpoints form one alternating
    // native cycle; no source key is reversed, retimed, repeated or removed.
    private static final NativeClip[] SPINS=NativeClip.loadSet("spin",2);
    private static final NativeClip SHEATHE=NativeClip.load("serpent_native_sheathe_0.bin");
    private static final NativeClip IDLE=NativeClip.load("serpent_native_idle.bin");
    private static final NativeClip CROUCH=NativeClip.load("serpent_native_crouch.bin");
    private static final NativeClip SPRINT=NativeClip.load("serpent_native_sprint.bin");

    public static boolean available(Clip clip,int variant) { return clip!=null; }

    public static float duration(Clip clip,int variant) {
        return clip==Clip.IDLE?0:clip==Clip.SPIN?SPINS[0].length()+SPINS[1].length():nativeClip(clip,variant).length();
    }

    /** Original source leg: 0 returns standing; 1 returns low carry. */
    public static float spinLegDuration(int leg){return SPINS[Math.floorMod(leg,2)].length();}
    public static Sample spinLeg(int leg,float time){return SPINS[Math.floorMod(leg,2)].at(nonnegative(time));}
    public static Matrix4f[] spinLegSkin(int leg,float time){return matrices(SPINS[Math.floorMod(leg,2)].skinAt(nonnegative(time)));}

    /** Standing variant 0 begins idle -> low; low variant 1 begins low -> idle. */
    public static int spinLegAt(int variant,float time) {
        int first=Math.floorMod(variant,2)==0?1:0;
        return spinCycleTime(time)<SPINS[first].length()?first:1-first;
    }

    /** Absolute action-clock end of the current native leg, for release-at-boundary. */
    public static float spinBoundary(int variant,float time) {
        float t=nonnegative(time),cycle=duration(Clip.SPIN,variant),local=t%cycle;
        int first=Math.floorMod(variant,2)==0?1:0;
        return t-local+(local<SPINS[first].length()?SPINS[first].length():cycle);
    }

    private static float spinCycleTime(float time){return nonnegative(time)%(SPINS[0].length()+SPINS[1].length());}
    private static float spinLocalTime(int variant,float time) {
        float t=spinCycleTime(time);int first=Math.floorMod(variant,2)==0?1:0;
        return t<SPINS[first].length()?t:t-SPINS[first].length();
    }

    /** Carry weights are continuous and preserve the original moving source poses. */
    public static Sample sample(Clip clip,int variant,float time,float movement,float crouch,float sprint) {
        float t=nonnegative(time);
        if(clip==Clip.SPIN)return SPINS[spinLegAt(variant,t)].at(spinLocalTime(variant,t));
        if(clip!=Clip.IDLE)return nativeClip(clip,variant).at(t);
        float low=clamp(crouch),run=clamp(sprint),total=low+run;
        Sample idle=IDLE.at(IDLE.loopTime(t));
        if(total<=0)return idle;
        Sample reverse=blend(SPRINT.at(SPRINT.loopTime(t)),CROUCH.at(CROUCH.loopTime(t)),low/total);
        return total>=1?reverse:blend(idle,reverse,smooth(total));
    }

    /**
     * Bind-local deformation before submitHeld's fixed +.160 translation and .47 scale.
     * Bone order: def_c_base, def_c_sword, def_c_brace, def_c_blade, def_c_arm_lock.
     * D_j=G*inverse(A_base)*A_j*inverse(B_j)*inverse(G).
     * Each returned matrix is an independent value and retains source scale/shear.
     */
    public static Matrix4f[] skin(Clip clip,int variant,float time,float crouch,float sprint) {
        float t=nonnegative(time);
        SkinTransform[] value;
        if(clip==Clip.SPIN)value=SPINS[spinLegAt(variant,t)].skinAt(spinLocalTime(variant,t));
        else if(clip!=Clip.IDLE)value=nativeClip(clip,variant).skinAt(t);
        else {
            float low=clamp(crouch),run=clamp(sprint),total=low+run;
            value=IDLE.skinAt(IDLE.loopTime(t));
            if(total>0) {
                SkinTransform[] reverse=blend(SPRINT.skinAt(SPRINT.loopTime(t)),
                        CROUCH.skinAt(CROUCH.loopTime(t)),low/total);
                value=total>=1?reverse:blend(value,reverse,smooth(total));
            }
        }
        return matrices(value);
    }

    private static Matrix4f[] matrices(SkinTransform[] value) {
        Matrix4f[] result=new Matrix4f[SKIN_BONES];
        for(int i=0;i<result.length;i++)result[i]=value[i].matrix();
        return result;
    }

    /** Fade a fixed bind-local entry difference, retaining the target's native motion. */
    static Matrix4f[] enterSkin(Matrix4f[] target,Matrix4f[] start,Matrix4f[] from,float remaining) {
        if(remaining<=0)return target;
        Matrix4f[] result=new Matrix4f[target.length];
        for(int i=0;i<result.length;i++) {
            if(remaining>=1){result[i]=new Matrix4f(from[i]);continue;}
            SkinTransform t=SkinTransform.from(target[i]),s=SkinTransform.from(start[i]),f=SkinTransform.from(from[i]);
            Quaternionf residual=new Quaternionf(f.rotation).mul(new Quaternionf(s.rotation).invert());
            Quaternionf rotation=new Quaternionf().slerp(residual,remaining).mul(t.rotation);
            result[i]=new SkinTransform(t.x+(f.x-s.x)*remaining,t.y+(f.y-s.y)*remaining,t.z+(f.z-s.z)*remaining,
                    rotation,t.xx+(f.xx-s.xx)*remaining,t.yy+(f.yy-s.yy)*remaining,t.zz+(f.zz-s.zz)*remaining,
                    t.xy+(f.xy-s.xy)*remaining,t.xz+(f.xz-s.xz)*remaining,t.yz+(f.yz-s.yz)*remaining).matrix();
        }
        return result;
    }

    static Matrix4f[] blendSkin(Matrix4f[] from,Matrix4f[] target,float u) {
        if(u<=0)return from;
        if(u>=1)return target;
        Matrix4f[] result=new Matrix4f[from.length];
        for(int i=0;i<result.length;i++)result[i]=SkinTransform.from(from[i]).blend(SkinTransform.from(target[i]),u).matrix();
        return result;
    }

    private static Sample blend(Sample a,Sample b,float u) {
        if(u<=0)return a;
        if(u>=1)return b;
        return new Sample(Pose.mixShortest(a.hand(),b.hand(),u),Pose.mixShortest(a.knife(),b.knife(),u),
                Pose.mixShortest(a.support(),b.support(),u),lerp(a.energy(),b.energy(),u));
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
            case IDLE -> throw new IllegalArgumentException("idle has no finite native sequence");
        };
    }

    private record SkinTransform(float x,float y,float z,Quaternionf rotation,
                                 float xx,float yy,float zz,float xy,float xz,float yz) {
        static SkinTransform from(Matrix4f matrix) {
            Matrix3f source=new Matrix3f(matrix),basis=new Matrix3f(source);
            // Polar rotation removes the source stretch before quaternion interpolation.
            for(int i=0;i<8;i++)basis.add(new Matrix3f(basis).invert().transpose()).scale(.5f);
            Quaternionf rotation=new Quaternionf().setFromNormalized(basis).normalize();
            Matrix3f stretch=new Matrix3f(basis).transpose().mul(source);
            return new SkinTransform(matrix.m30(),matrix.m31(),matrix.m32(),rotation,stretch.m00(),stretch.m11(),stretch.m22(),
                    (stretch.m01()+stretch.m10())*.5f,(stretch.m02()+stretch.m20())*.5f,(stretch.m12()+stretch.m21())*.5f);
        }
        Matrix4f matrix() {
            Matrix4f stretch=new Matrix4f(xx,xy,xz,0, xy,yy,yz,0, xz,yz,zz,0, 0,0,0,1);
            return new Matrix4f().translation(x,y,z).rotate(rotation).mul(stretch);
        }
        SkinTransform blend(SkinTransform b,float u) {
            return new SkinTransform(lerp(x,b.x,u),lerp(y,b.y,u),lerp(z,b.z,u),
                    new Quaternionf(rotation).slerp(b.rotation,u),lerp(xx,b.xx,u),lerp(yy,b.yy,u),
                    lerp(zz,b.zz,u),lerp(xy,b.xy,u),lerp(xz,b.xz,u),lerp(yz,b.yz,u));
        }
    }

    private static final class NativeClip {
        private final float fps;
        private final float[][] frames;
        private final boolean loop;
        private NativeClip(float fps,float[][] frames,boolean loop){this.fps=fps;this.frames=frames;this.loop=loop;}
        static NativeClip[] loadSet(String group,int count) {
            NativeClip[] result=new NativeClip[count];
            for(int i=0;i<count;i++)result[i]=load("serpent_native_"+group+"_"+i+".bin");
            return result;
        }
        static NativeClip load(String name) {
            String path="/assets/apexduet/animations/"+name;
            try(var stream=SerpentStingNative.class.getResourceAsStream(path)) {
                if(stream==null)throw new java.io.IOException("missing native serpent motion "+path);
                var in=new java.io.DataInputStream(stream);
                if(in.readInt()!=0x534E4154||in.readInt()!=3)throw new java.io.IOException("invalid native serpent motion header");
                float fps=in.readFloat();int count=in.readInt();
                if(!Float.isFinite(fps)||fps<=0||fps>240||count<2||count>12000)
                    throw new java.io.IOException("invalid native serpent motion dimensions");
                float[][] frames=new float[count][FLOATS_PER_FRAME];
                for(float[] frame:frames) {
                    for(int i=0;i<frame.length;i++) {
                        frame[i]=in.readFloat();
                        if(!Float.isFinite(frame[i]))throw new java.io.IOException("nonfinite native serpent motion");
                    }
                    for(int offset:new int[]{3,10,17})validateRotation(frame,offset);
                    for(int j=0;j<SKIN_BONES;j++)validateRotation(frame,21+j*SKIN_STRIDE+3);
                }
                if(in.read()!=-1)throw new java.io.IOException("trailing native serpent motion data");
                boolean loop=name.equals("serpent_native_idle.bin")||name.equals("serpent_native_crouch.bin")
                        ||name.equals("serpent_native_sprint.bin");
                return new NativeClip(fps,frames,loop);
            }catch(java.io.IOException error){throw new IllegalStateException("Cannot load original HookSword motion",error);}
        }
        private static void validateRotation(float[] frame,int offset)throws java.io.IOException {
            float norm=0;for(int j=0;j<4;j++)norm+=frame[offset+j]*frame[offset+j];
            if(Math.abs(norm-1)>.001f)throw new java.io.IOException("nonunit native serpent rotation");
        }
        float length(){return (frames.length-1)/fps;}
        float loopTime(float time){return time%length();}
        Sample at(float time) {
            float frame=Math.clamp(time*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            Pose hand=pose(frames[lo],frames[hi],0,u),knife=pose(frames[lo],frames[hi],7,u);
            Pose support=pose(frames[lo],frames[hi],14,u);
            float dx=position(7,lo,hi,u)-knife.x(),dy=position(8,lo,hi,u)-knife.y(),dz=position(9,lo,hi,u)-knife.z();
            // Emissive baseline only. No guessed sound or VFX notifications are baked here.
            // Share the weapon translation correction: authored releases/grip offsets remain intact.
            return new Sample(hand.shift(dx,dy,dz,0,0,0),knife.shift(dx,dy,dz,0,0,0),
                    new Pose(position(14,lo,hi,u),position(15,lo,hi,u),position(16,lo,hi,u),
                            support.angle(),support.pitch(),support.roll()),.35f);
        }
        private float position(int channel,int lo,int hi,float u) {
            float a=frames[lo][channel],b=frames[hi][channel];
            if(u<=0||lo==hi)return a;
            if(u>=1)return b;
            float delta=b-a;
            int previous=lo>0?lo-1:loop?frames.length-2:lo;
            int next=hi+1<frames.length?hi+1:loop?1:hi;
            float before=previous==lo?delta:a-frames[previous][channel];
            float after=next==hi?delta:frames[next][channel]-b;
            float m0=tangent(before,delta),m1=tangent(delta,after),u2=u*u,u3=u2*u;
            return (2*u3-3*u2+1)*a+(u3-2*u2+u)*m0+(-2*u3+3*u2)*b+(u3-u2)*m1;
        }
        private static float tangent(float a,float b) {return a*b<=0?0:2*a*b/(a+b);}
        SkinTransform[] skinAt(float time) {
            float frame=Math.clamp(time*fps,0,frames.length-1);
            int lo=(int)frame,hi=Math.min(lo+1,frames.length-1);float u=frame-lo;
            SkinTransform[] result=new SkinTransform[SKIN_BONES];float[] a=frames[lo],b=frames[hi];
            for(int j=0;j<result.length;j++) {
                int o=21+j*SKIN_STRIDE;
                result[j]=new SkinTransform(lerp(a[o],b[o],u),lerp(a[o+1],b[o+1],u),lerp(a[o+2],b[o+2],u),
                        rotation(a,b,o,u),lerp(a[o+7],b[o+7],u),lerp(a[o+8],b[o+8],u),lerp(a[o+9],b[o+9],u),
                        lerp(a[o+10],b[o+10],u),lerp(a[o+11],b[o+11],u),lerp(a[o+12],b[o+12],u));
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
    private static float nonnegative(float f){return Float.isFinite(f)?Math.max(0,f):0;}
    private static float lerp(float a,float b,float u){return a+(b-a)*u;}
    private static float clamp(float f){return Math.clamp(Float.isFinite(f)?f:0,0,1);}
    private static float smooth(float f){float u=clamp(f);return u*u*(3-2*u);}
    private SerpentStingNative() {}
}
