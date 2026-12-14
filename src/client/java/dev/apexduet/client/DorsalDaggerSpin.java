package dev.apexduet.client;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.DorsalDaggerMotion.Clip.SPIN;
import static dev.apexduet.client.Motion.Pose;

/** One native entry, then the native high-speed SPAM activity without its recovery tail. */
public final class DorsalDaggerSpin {
    private static final float ACTIVE_START=4f/30f;
    private static final float ENTRY_SEAM=.13f,LOOP_SEAM=.05f;

    private static float activeEnd(int variant) {
        // One measured 360-degree native angular path from f4, before slowdown at f21.
        // These subframe endpoints retain native interpolation and never retime the track.
        return Math.floorMod(variant,2)==0?11.74766683f/30f:11.36752930f/30f;
    }

    public static float period(int variant) {
        return activeEnd(variant)-ACTIVE_START;
    }

    public static float entryDuration(int variant) {
        return DorsalDaggerMotion.spinEntryDuration(Math.floorMod(variant,2));
    }

    /** Real SPAM source seconds; the activity start while the entry is playing. */
    public static float clock(int variant,float time) {
        return Math.min(ACTIVE_START+phase(variant,age(time)),Math.nextDown(activeEnd(variant)));
    }

    private static float age(float time) {
        return Float.isFinite(time)?Math.max(0,time):0;
    }

    private static float phase(int variant,float age) {
        float period=period(variant);
        // Double subtraction/modulo keeps even very long finite holds in the source window.
        float phase=(float)(Math.max(0d,(double)age-entryDuration(variant))%period);
        return Math.min(phase,Math.nextDown(period));
    }

    public static DorsalDaggerMotion.Sample sample(int variant,float time) {
        int v=Math.floorMod(variant,2);
        float age=age(time),entry=entryDuration(v);
        if(age<entry)return DorsalDaggerMotion.spinEntry(v,age);
        float local=phase(v,age);
        boolean first=(double)age-entry<period(v);
        float seam=first?ENTRY_SEAM:LOOP_SEAM;
        var target=DorsalDaggerMotion.sample(SPIN,v,clock(v,age),0,0,0);
        if(local>=seam)return target;
        var from=first?DorsalDaggerMotion.spinEntry(v,entry):
                DorsalDaggerMotion.sample(SPIN,v,activeEnd(v),0,0,0);
        if(local==0)return from;
        var zero=DorsalDaggerMotion.sample(SPIN,v,ACTIVE_START,0,0,0);
        float weight=weight(local,seam);
        return new DorsalDaggerMotion.Sample(
                residual(from.hand(),zero.hand(),target.hand(),weight,false),
                residual(from.knife(),zero.knife(),target.knife(),weight,true),
                residual(from.support(),zero.support(),target.support(),weight,false),
                target.unfold()+(from.unfold()-zero.unfold())*weight,
                target.energy()+(from.energy()-zero.energy())*weight,
                target.beam()+(from.beam()-zero.beam())*weight);
    }

    public static Matrix4f[] skin(int variant,float time) {
        int v=Math.floorMod(variant,2);
        float age=age(time),entry=entryDuration(v);
        if(age<entry)return DorsalDaggerMotion.spinEntrySkin(v,age);
        float local=phase(v,age);
        boolean first=(double)age-entry<period(v);
        float seam=first?ENTRY_SEAM:LOOP_SEAM;
        Matrix4f[] target=DorsalDaggerMotion.skin(SPIN,v,clock(v,age),0,0);
        if(local>=seam)return target;
        Matrix4f[] from=first?DorsalDaggerMotion.spinEntrySkin(v,entry):
                DorsalDaggerMotion.skin(SPIN,v,activeEnd(v),0,0);
        if(local==0)return from;
        Matrix4f[] zero=DorsalDaggerMotion.skin(SPIN,v,ACTIVE_START,0,0);
        float weight=weight(local,seam);
        for(int i=0;i<target.length;i++) {
            Matrix4f delta=new Matrix4f(from[i]).mul(new Matrix4f(zero[i]).invert());
            Vector3f position=delta.getTranslation(new Vector3f()).mul(weight);
            Quaternionf rotation=delta.getUnnormalizedRotation(new Quaternionf()).normalize();
            // Rigid bone correction retains the target's native stretch; no extra scale/shear.
            target[i]=new Matrix4f().translation(position)
                    .rotate(new Quaternionf().slerp(rotation,weight)).mul(target[i]);
        }
        return target;
    }

    private static Pose residual(Pose from,Pose zero,Pose target,float weight,boolean rigid) {
        float angle,pitch,roll;
        if(rigid) {
            Quaternionf delta=from.rotation().mul(zero.rotation().invert()).normalize();
            Vector3f e=new Quaternionf().slerp(delta,weight).mul(target.rotation()).normalize()
                    .getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
            angle=e.z;pitch=e.y;roll=e.x;
        } else {
            angle=target.angle()+shortest(from.angle()-zero.angle())*weight;
            pitch=target.pitch()+shortest(from.pitch()-zero.pitch())*weight;
            roll=target.roll()+shortest(from.roll()-zero.roll())*weight;
        }
        return new Pose(target.x()+(from.x()-zero.x())*weight,
                target.y()+(from.y()-zero.y())*weight,target.z()+(from.z()-zero.z())*weight,
                angle,pitch,roll);
    }

    private static float shortest(float degrees) {
        return (float)Math.IEEEremainder(degrees,360);
    }

    private static float weight(float local,float seam) {
        float u=local/seam;
        return 1-u*u*(3-2*u);
    }

    private DorsalDaggerSpin() {}
}
