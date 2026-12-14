package dev.apexduet.client;

import org.joml.Vector3f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import static dev.apexduet.client.Motion.Pose;

/** The vanilla arm reaches the grip from a shoulder below the view, never from the camera. */
public final class DorsalDaggerView {
    public static final float ARM_WIDTH=.44f,ARM_LENGTH=.52f;
    private static final float PALM_END=(9.4f-8.8f)*ARM_LENGTH/16f;
    private static final float PALM_DEPTH=.5f*ARM_WIDTH/16f;

    /** Seat the vanilla square palm on a held handle; preserve recorded releases. */
    public static DorsalDaggerMotion.Sample adapt(DorsalDaggerMotion.Sample source,float crouch,float sprint) {
        Pose hand=source.hand(),knife=source.knife();
        float distance=new Vector3f(hand.x(),hand.y(),hand.z()).distance(knife.x(),knife.y(),knife.z());
        float contact=1-Motion.smooth((distance-.055f)/.060f);
        hand=hand.shift((knife.x()-hand.x())*contact,(knife.y()-hand.y())*contact,
                (knife.z()-hand.z())*contact,0,0,0);
        float low=Math.clamp(crouch,0,1),run=Math.clamp(sprint,0,1)*(1-low);
        float outward=.055f+.055f*run+.12f*low;
        // Native fingers can approach the lens much more closely than a vanilla cuboid.
        float back=Math.max(0,hand.z()+.215f);
        back*=Motion.smooth(back/.03f);
        float depth=-.025f-back;
        // Near-lens native fingers can also lie below the view. Raise the whole
        // assembly continuously, retaining the knife/hand relation and all turns.
        float nearLift=Math.max(0,.6302f*(hand.z()+depth)-(hand.y()-.008f))
                *Motion.smooth(back/.08f);
        nearLift*=Motion.smooth(nearLift/.025f);
        // Raise the complete hand/knife assembly together, retaining the recorded grip.
        float vertical=.047f+nearLift;
        return new DorsalDaggerMotion.Sample(hand.shift(outward,vertical,depth,0,0,0),
                knife.shift(outward,vertical,depth,0,0,0),
                source.support().shift(outward,vertical,depth,0,0,0),
                source.unfold(),source.energy(),source.beam());
    }

    public static ArmFrame arm(Pose grip,boolean right,boolean mirror) {
        Vector3f shoulder=new Vector3f(right?.64f:-.58f,right?-.88f:-.90f,-.28f);
        Vector3f y=new Vector3f(grip.x(),grip.y(),grip.z()).sub(shoulder).normalize();
        Vector3f x=new Vector3f(-1,0,0).fma(y.x(),y);
        if(x.lengthSquared()<1e-5f)x.set(0,0,1).fma(-y.z,y);
        x.normalize();
        Vector3f z=new Vector3f(x).cross(y);
        Vector3f baseY=new Vector3f(y);
        Quaternionf frame=new Quaternionf().setFromNormalized(
                new Matrix3f().setColumn(0,x).setColumn(1,y).setColumn(2,z));
        // Use the complete native palm quaternion. Splitting Euler roll from yaw/pitch
        // made the square arm flip at equivalent Euler branches during quick turns.
        Quaternionf palmRotation=grip.rotation();
        Quaternionf relative=new Quaternionf(frame).invert().mul(palmRotation).normalize();
        // A cuboid forearm cannot follow finger articulation. A bounded periodic
        // twist keeps its elbow stable, including the native quaternion sign seam.
        float axial=.95f*(2*relative.w*relative.y);
        x.rotateAxis(axial,baseY.x,baseY.y,baseY.z);
        y=baseY;
        z.set(x).cross(y);
        // Put the handle through the upper palm, rather than floating on its far rim.
        Vector3f palmCenter=new Vector3f(grip.x(),grip.y(),grip.z()).fma(-PALM_END,y).fma(PALM_DEPTH,z);
        float sign=mirror?-1:1;
        return new ArmFrame(sign*palmCenter.x,palmCenter.y,palmCenter.z,x.x,sign*x.y,sign*x.z,
                sign*y.x,y.y,y.z,sign*z.x,z.y,z.z);
    }

    private DorsalDaggerView() {}
}
