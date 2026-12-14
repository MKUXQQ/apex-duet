package dev.apexduet.client;

import org.joml.Vector3f;

final class ShadowHookArms {
    static final float WIDTH = .52f, LENGTH = .80f;

    // Keep the sleeve end outside the view even when the hand crosses all the way to the left.
    static float length(ArmFrame frame) {
        float reach = Math.max(0, -frame.z() - .045f) / Math.max(.2f, -frame.yz());
        // A nearly horizontal forearm leaves the side of the view well before the near plane.
        float lateral = Math.abs(frame.yx()) - 1.35f * frame.yz();
        if (lateral > .1f) {
            float edge = -1.35f * frame.z() + Math.copySign(1, frame.yx()) * frame.x() + .19f;
            reach = Math.min(reach, edge / lateral);
        }
        return Math.clamp(reach / .75f, LENGTH, 1.90f);
    }

    // Bend away from the bottom edge during the cross-body sweep. The final three
    // pixels belong to the hand and never stretch when the forearm has to reach farther.
    static Bend bend(ArmFrame f) {
        float across = Motion.smooth((.26f - Math.copySign(1, -f.yx()) * f.x()) / .58f);
        float amount = across * Motion.smooth((Math.abs(f.yx()) - .54f) / .34f);
        float high = Motion.smooth((f.y() - .015f) / .21f)*Math.clamp(f.x()/.15f,-1f,1f);
        return new Bend(f, length(f), amount, high);
    }

    record Bend(ArmFrame f, float length, float amount, float high) {
        Vector3f point(float x, float y, float z) {
            return point(x,y,z,new Vector3f());
        }

        Vector3f point(float x, float y, float z, Vector3f dest) {
            // All extra reach belongs behind the wrist. Pinch the cuff at skin row 7
            // so the closed hand keeps its own square silhouette even with a plain skin.
            float d = ((8.8f-y)*LENGTH + Math.max(0,6-y)*(length-LENGTH)*1.5f) / 16;
            float scale = .75f + .25f*Motion.smooth(Math.abs(y-7) / (y>7 ? 1 : 3));
            float px = x*scale*WIDTH/16, pz = z*scale*WIDTH/16;
            float lift = amount*d*(.38f-.50f*d);
            float slope = amount*(.38f-d);
            // The raised fist stays upright as the elbow swings out to the side.
            float lateral = high*d*(.65f*d-.26f);
            float turn = high*(1.30f*d-.26f);
            float cos = 1/(float)Math.sqrt(1+slope*slope+turn*turn);
            float normal = (px*f.xy()+pz*f.zy())*slope + (px*f.xx()+pz*f.zx())*turn;
            float along = -d + normal*cos;
            float tilt = -normal*cos*cos/(1+cos);
            return dest.set(f.x()+px*f.xx()+along*f.yx()+pz*f.zx()+lateral+turn*tilt,
                    f.y()+px*f.xy()+along*f.yy()+pz*f.zy()+lift+slope*tilt,
                    f.z()+px*f.xz()+along*f.yz()+pz*f.zz());
        }
    }

    static ArmFrame at(ShadowHookMotion.Sample sample, boolean main, boolean mirror) {
        var wrist = main ? sample.main() : sample.off();
        float side = main != mirror ? 1 : -1;
        Vector3f socket = new Vector3f(mirror ? -wrist.x() : wrist.x(), wrist.y(), wrist.z());
        // Let the sleeve leave through the bottom edge as the wrist crosses the view.
        float cross = main ? Motion.smooth((.30f - wrist.x()) / .34f) : 0;
        float high = Motion.smooth((wrist.y() + .14f) / .34f);
        float elbowX = side * (main ? .67f - .08f * high : .74f + .14f * high);
        float elbowY = -.56f + cross * .19f * (1 - high) - (main ? .15f * high : 0);
        Vector3f y = new Vector3f(socket.x - elbowX, socket.y - elbowY,
                socket.z + .145f).normalize();
        // Flatten the open palm behind the rotating handle, keeping the ring as the pivot.
        float open = main ? sample.open() : 0;
        if (open > 0) y.lerp(new Vector3f(-side * .88f, .47f, .055f), open).normalize();
        Vector3f x = new Vector3f(-1, 0, 0).fma(y.x, y).normalize();
        Vector3f z = x.cross(y, new Vector3f());
        float twist = side * (.12f + .45f * (float)Math.sin(Math.toRadians(wrist.roll())));
        x.rotateAxis(twist, y.x, y.y, y.z);
        z.rotateAxis(twist, y.x, y.y, y.z);
        // The ring moves onto the distal corner of the vanilla palm when the hand opens.
        socket.fma(-.014f - .042f * open, y).fma(.012f + .060f * open, z).fma(-side * (.011f + .022f * open), x);
        return new ArmFrame(socket.x, socket.y, socket.z, x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z);
    }

    private ShadowHookArms() {}
}
