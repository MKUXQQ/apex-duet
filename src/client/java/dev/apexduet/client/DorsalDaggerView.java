package dev.apexduet.client;

import org.joml.Vector3f;
import static dev.apexduet.client.Motion.Pose;

/** The vanilla arm reaches the grip from a shoulder below the view, never from the camera. */
public final class DorsalDaggerView {
    public static final float ARM_WIDTH=.276764f;
    private static final float PALM_END=(10f-8.8f)*1.04f/16f;
    private static final float PALM_DEPTH=2f*ARM_WIDTH/16f;

    public static ArmFrame arm(Pose grip,boolean right,boolean mirror) {
        Vector3f shoulder=new Vector3f(right?.64f:-.58f,right?-.88f:-.90f,-.28f);
        Vector3f y=new Vector3f(grip.x(),grip.y(),grip.z()).sub(shoulder).normalize();
        Vector3f x=new Vector3f(-1,0,0).fma(y.x(),y).normalize();
        // Turn the original skin around the forearm; the grip remains in the same place.
        x.rotateAxis(grip.roll()*(float)Math.PI/180f,y.x,y.y,y.z);
        Vector3f z=new Vector3f(x).cross(y);
        // Both vanilla arm widths end at y=10px; seat the grip on its visible -Z rim.
        Vector3f palm=new Vector3f(grip.x(),grip.y(),grip.z()).fma(-PALM_END,y).fma(PALM_DEPTH,z);
        float sign=mirror?-1:1;
        return new ArmFrame(sign*palm.x,palm.y,palm.z,x.x,sign*x.y,sign*x.z,
                sign*y.x,y.y,y.z,sign*z.x,z.y,z.z);
    }

    private DorsalDaggerView() {}
}
