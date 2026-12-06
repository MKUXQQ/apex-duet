package dev.apexduet.client;

import static dev.apexduet.client.Motion.Pose;

public record ArmFrame(float x,float y,float z,float xx,float xy,float xz,
                       float yx,float yy,float yz,float zx,float zy,float zz) {
    public org.joml.Vector3f point(float px,float py,float pz) {
        return new org.joml.Vector3f(x+xx*px+yx*py+zx*pz,
                y+xy*px+yy*py+zy*pz,z+xz*px+yz*py+zz*pz);
    }

    public org.joml.Quaternionf rotation() {
        return new org.joml.Quaternionf().setFromNormalized(new org.joml.Matrix3f(
                xx,xy,xz,yx,yy,yz,zx,zy,zz));
    }

    public static ArmFrame at(Pose wrist, boolean right, boolean mirror) {
        float side=(right!=mirror)?1:-1;
        float x=(mirror?-wrist.x():wrist.x())+side*.024f, y=wrist.y()-.019f, z=wrist.z()+.014f;
        float yx=x-side*.61f, yy=y+.66f, yz=z-.11f;
        float length=(float)Math.sqrt(yx*yx+yy*yy+yz*yz);
        yx/=length; yy/=length; yz/=length;
        // The skin's -X points to the player's right and its front (-Z) faces up over the grip.
        float xx=-1+yx*yx, xy=yx*yy, xz=yx*yz;
        float width=(float)Math.sqrt(xx*xx+xy*xy+xz*xz);
        xx/=width; xy/=width; xz/=width;
        float zx=xy*yz-xz*yy, zy=xz*yx-xx*yz, zz=xx*yy-xy*yx;
        double twist=side*(.24+.30*Math.sin(Math.toRadians(wrist.roll())));
        float c=(float)Math.cos(twist),s=(float)Math.sin(twist);
        return new ArmFrame(x,y,z,xx*c-zx*s,xy*c-zy*s,xz*c-zz*s,yx,yy,yz,
                zx*c+xx*s,zy*c+xy*s,zz*c+xz*s);
    }

    /** Builds the vanilla arm basis at the wrist and applies the animated wrist rotation to it. */
    public static ArmFrame atAnimated(Pose wrist, boolean right, boolean mirror) {
        Pose positionOnly = new Pose(wrist.x(), wrist.y(), wrist.z(), 0, 0, 0);
        ArmFrame base = at(positionOnly, right, mirror);
        org.joml.Quaternionf rotation = base.rotation().mul(wrist.rotation());
        org.joml.Vector3f xAxis = rotation.transform(new org.joml.Vector3f(1, 0, 0));
        org.joml.Vector3f yAxis = rotation.transform(new org.joml.Vector3f(0, 1, 0));
        org.joml.Vector3f zAxis = rotation.transform(new org.joml.Vector3f(0, 0, 1));
        return new ArmFrame(base.x(), base.y(), base.z(),
                xAxis.x, xAxis.y, xAxis.z, yAxis.x, yAxis.y, yAxis.z,
                zAxis.x, zAxis.y, zAxis.z);
    }
}
