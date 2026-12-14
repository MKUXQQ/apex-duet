package dev.apexduet.client;

import org.joml.Vector3f;

final class RaikiriArms {
    private RaikiriArms() {}

    static ArmFrame at(Motion.Pose wrist, Motion.Pose blade, boolean right, boolean mirror) {
        float side = (right != mirror) ? 1 : -1;
        Vector3f socket = new Vector3f(mirror ? -wrist.x() : wrist.x(), wrist.y(), wrist.z());
        if (!right) {
            Vector3f axis = blade.rotation().transform(new Vector3f(1,0,0));
            Vector3f grip = new Vector3f(blade.x(),blade.y(),blade.z()).fma(-.105f,axis);
            float hold = Motion.smooth((.115f-grip.distance(wrist.x(),wrist.y(),wrist.z()))/.06f);
            if (mirror) axis.x = -axis.x;
            socket.fma(-.039f*hold,axis);
        }
        float high = Motion.smooth((socket.y-.04f)/.12f);
        Vector3f y = new Vector3f(socket.x - side*(.43f+.42f*high), Math.max(.31f,socket.y+.76f),
                Math.clamp(socket.z*.31f,-.22f,-.04f)).normalize();
        Vector3f x = new Vector3f(-1,0,0).fma(y.x,y).normalize();
        Vector3f z = x.cross(y,new Vector3f());
        float twist = (float)(side*(.18 + .30*Math.sin(Math.toRadians(wrist.roll()))));
        x.rotateAxis(twist,y.x,y.y,y.z);
        z.rotateAxis(twist,y.x,y.y,y.z);
        // The end of the classic and slim palm is at (10-8.8)*.72/16 = .054.
        Vector3f origin = socket.fma(-.042f,y).fma(.035f,z);
        return new ArmFrame(origin.x,origin.y,origin.z,x.x,x.y,x.z,y.x,y.y,y.z,z.x,z.y,z.z);
    }
}
