package dev.apexduet.client;

import static dev.apexduet.client.Motion.*;

public final class InspectProps {
    static final float BITE=1.19f;
    public enum Part { BOTTLE, CORK, STICKS, SUSHI }

    public static boolean active(Clip clip, float time) {
        if (clip == Clip.TOAST) return time >= .37f && time < 8.76f;
        return clip == Clip.SUSHI_FRONT && time >= .21f && time < 1.86f;
    }
    static boolean sabre(float time){return time>=1.34f&&time<=2.49f;}

    static Pose local(Pose pose, float x, float y) {
        double roll = Math.toRadians(pose.roll());
        double pitch = Math.toRadians(pose.pitch());
        double angle = Math.toRadians(pose.angle());
        double py = y * Math.cos(roll), pz = y * Math.sin(roll);
        double px = x * Math.cos(pitch) + pz * Math.sin(pitch);
        return pose.shift((float)(px * Math.cos(angle) - py * Math.sin(angle)),
                (float)(px * Math.sin(angle) + py * Math.cos(angle)),
                (float)(pz * Math.cos(pitch) - x * Math.sin(pitch)), 0, 0, 0);
    }

    private static Pose bottle(Pose wrist, float time) {
        float u = Math.clamp((time - .37f) / 1.04f, 0f, 1f);
        float arc=4*u*(1-u);
        return new Pose(wrist.x()+.035f-.045f*arc,wrist.y()+.04f+.235f*arc,
                wrist.z()-.04f*arc,wrist.angle()+(1-smooth(u))*170,0,-wrist.pitch());
    }

    static Pose capHand(Pose wrist,float time){
        if(time<=3.84f||time>=7.34f)return wrist;
        Pose left=Motion.pose(Clip.TOAST,false,time,0);
        Pose neck=local(bottle(left,time),0,.35f);
        float mix=smooth((time-3.84f)/.52f)*smooth((7.34f-time)/.26f);
        return wrist.shift((neck.x()+.027f-wrist.x())*mix,(neck.y()-.021f-wrist.y())*mix,
                (neck.z()+.024f-wrist.z())*mix,0,0,0);
    }

    public static Pose pose(Part part, Clip clip, float time, Pose wrist) {
        if (!active(clip, time)) return null;
        if (clip == Clip.TOAST) {
            if (part == Part.BOTTLE) return bottle(wrist, time);
            if (part != Part.CORK || time >= 7.77f) return null;
            float flight = Math.max(0, time - 7.08f);
            Pose neck = flight == 0 ? bottle(wrist, time) : bottle(Motion.pose(clip, false, 7.08f, 0), 7.08f);
            return local(neck, 0, .35f).shift(flight * .5f, flight * (1.8f - .9f * flight),
                    -flight * .24f, -flight * 330, 0, 0);
        }
        if (part != Part.STICKS && part != Part.SUSHI) return null;
        Pose sticks = chopsticks(wrist);
        if (part == Part.STICKS) return sticks;
        if (time >= BITE) return null;
        return clamped(sticks);
    }
    private static Pose chopsticks(Pose wrist) {
        return wrist.shift(0,.015f,-.043f,0,0,0);
    }
    private static Pose clamped(Pose sticks) {
        // The two tapered working ends straddle the front and back of the topping.
        return local(sticks,.371f,0).shift(0,0,0,0,0,180);
    }
}
