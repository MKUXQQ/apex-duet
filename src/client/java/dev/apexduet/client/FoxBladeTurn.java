package dev.apexduet.client;

import dev.apexduet.client.Motion.Pose;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Fits the rigid, grip-local mesh to the filmed grip and tip under the 70 degree hand projection. */
final class FoxBladeTurn {
    private static final float PX=FoxBladeMotion.PIXEL;
    private static final float TIP_X=.745f,TIP_Y=.054f;
    static final float LENGTH=(float)Math.hypot(TIP_X,TIP_Y)*FoxBladeMotion.SCALE;
    private static final float AXIS=(float)Math.atan2(TIP_Y,TIP_X);
    private static final float RAD=(float)(Math.PI/180);

    private static Vector3f grip(FoxBladeMotion.Aim aim){
        float depth=aim.palmDepth();
        return new Vector3f((aim.gripU()-160)*PX*depth,(90-aim.gripV())*PX*depth,-depth);
    }

    private static Vector3f resolve(boolean right,FoxBladeMotion.Aim aim,Vector3f grip){
        var ray=new Vector3f((aim.tipU()-160)*PX,(90-aim.tipV())*PX,-1);
        float norm=ray.lengthSquared(),middle=grip.dot(ray)/norm;
        float half=(float)Math.sqrt(Math.max(0,(LENGTH*LENGTH-grip.lengthSquared())/norm+middle*middle));
        // The filmed tips project forward; only select the near solution when its recorded
        // depth actually agrees with it. Interpolating the roots bends a rigid tip off its ray.
        float branch=middle-half>.09f && Math.abs(aim.tipDepth()-(middle-half))<.075f
                && aim.tipDepth()<middle ? -1 : 1;
        var forward=ray.mul(middle+half*branch).sub(grip);
        if(forward.lengthSquared()<1e-8f)forward.set(right?1:-1,0,0);
        return forward.normalize();
    }

    /** Solve complete rigid orientations at landmarks, never across a view-axis pole. */
    static Quaternionf frame(FoxBladeMotion.Aim aim){
        var grip=grip(aim);
        var forward=resolve(true,aim,grip);
        var up=new Vector3f(grip).negate().cross(forward);
        if(up.lengthSquared()<1e-9f)up.set(0,1,0).cross(forward);
        up.normalize();
        var face=new Vector3f(forward).cross(up);
        return new Quaternionf().setFromNormalized(new Matrix3f(forward,up,face))
                .rotateX(aim.bank()*RAD).rotateZ(-AXIS);
    }

    static Pose at(boolean right,FoxBladeMotion.Aim aim){return at(right,aim,frame(aim));}

    static Pose at(boolean right,FoxBladeMotion.Aim aim,Quaternionf reference){
        var grip=grip(aim);
        // Invert the recorded landmarks only: intermediate tip-over-grip rays are ill-conditioned.
        var e=reference.getEulerAnglesZYX(new Vector3f()).div(RAD);
        return new Pose(grip.x,grip.y,grip.z,e.z,e.y,e.x);
    }

    /** Place pixel 8.8 of the original player arm at the palm, with the cuff following the filmed forearm. */
    static ArmFrame arm(Pose palm,boolean right,boolean mirror){
        float a=palm.angle()*RAD,b=palm.pitch()*RAD;
        var towardEye=new Vector3f(-palm.x(),-palm.y(),-palm.z()).normalize();
        var alongImage=new Vector3f((float)Math.cos(a),-(float)Math.sin(a),0);
        alongImage.fma(-alongImage.dot(towardEye),towardEye).normalize();
        var y=alongImage.mul(-(float)Math.cos(b)).fma(-(float)Math.sin(b),towardEye);
        var x=new Vector3f(-1,0,0);
        x.fma(-x.dot(y),y);
        if(x.lengthSquared()<1e-7f)x.set(0,0,-1).fma(-y.dot(0,0,-1),y);
        x.normalize().rotateAxis(palm.roll()*RAD,y.x,y.y,y.z);
        var z=new Vector3f(x).cross(y);
        float sign=mirror?-1:1;
        // The opposite vanilla limb already has mirrored UVs and geometry. Keep its basis right-handed.
        return new ArmFrame(sign*palm.x(),palm.y(),palm.z(),x.x,sign*x.y,sign*x.z,
                sign*y.x,y.y,y.z,sign*z.x,z.y,z.z);
    }
    private FoxBladeTurn(){}
}
