package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Vector3f;

import static dev.apexduet.client.Motion.smooth;
import static dev.apexduet.client.ShadowHookMotion.*;

/** Level 2 violet variant. Times below are relative to each clip, in the source's 30 Hz frames. */
final class ShadowHookFx {
    interface Path { Sample at(float seconds); }

    // Same local edge as the exported hook, in thousandths of a render unit.
    private static final float[][] EDGE = {
            {181,34},{187,30},{193,29},{198,29},{206,31},{213,34},{221,39},{229,45},{236,52},
            {244,61},{250,69},{256,79},{262,90},{267,101},{272,114},{276,126},{279,137},{282,149}};
    private static final float TIP_X = .282f, TIP_Y = .149f;
    private static final class Loop {
        static final SpinTrail TRAIL = new SpinTrail(SPIN.duration(), t -> SPIN.sample(t).blade(), TIP_X,TIP_Y,0,0);
    }
    private static final int TURN = 0, CUT = 1, RIM = 2, CRYSTAL = 3;

    private static float flash(ShadowHookMotion action, float frame) {
        float peak = switch (action) {
            case SLASH -> 5.45f;
            case RETURN -> 5.95f;
            case RISE -> 5.6f;
            case HEAVY -> 4f;
            default -> -10;
        };
        return smooth((frame - peak + 2.3f) / 1.65f) * smooth((peak + 2.1f - frame) / 1.55f);
    }

    static void edge(PoseStack poses, SubmitNodeCollector out, ShadowHookMotion action, float time) {
        float pulse = flash(action, time * 30);
        out.order(4).submitCustomGeometry(poses, ShadowHookSurface.effects(), (p, v) -> {
            var m = p.pose();
            float side = m.m20()*m.m30() + m.m21()*m.m31() + m.m22()*m.m32() > 0 ? -1 : 1;
            for (int i=1; i<EDGE.length; i++) {
                bevel(p,v,i-1,side,0); bevel(p,v,i-1,side,1);
                bevel(p,v,i,side,1); bevel(p,v,i,side,0);
            }
            // The point is the end of the bevel. Only the crystal produces a burst.
            if (pulse > .004f) {
                var right = new Vector3f(m.m00(),m.m10(),m.m20()).normalize();
                var up = new Vector3f(m.m01(),m.m11(),m.m21()).normalize();
                var spot = new Vector3f();
                float size = action == HEAVY ? .077f : .052f;
                for (int i=0; i<4; i++) {
                    int u = i==0 || i==3 ? 0 : 1, row = i/2;
                    spot.set(.194f,.004f,side*.0135f).fma((2*u-1)*size,right).fma((1-2*row)*size,up);
                    point(p,v,spot.x,spot.y,spot.z,u,row,CRYSTAL,1,pulse);
                }
            }
        });
    }

    private static void bevel(PoseStack.Pose p, VertexConsumer v, int i, float side, int row) {
        var a = EDGE[Math.max(0,i-1)];
        var b = EDGE[Math.min(i+1,EDGE.length-1)];
        float dx = b[0]-a[0], dy = b[1]-a[1], u = i/(EDGE.length-1f);
        float d = (row-.5f)*(.013f+.010f*u)/(float)Math.sqrt(dx*dx+dy*dy);
        float z = side*(.00185f-.00155f*u);
        point(p,v,EDGE[i][0]*.001f-dy*d,EDGE[i][1]*.001f+dx*d,z,u,row,RIM,1,.26f+.59f*u);
    }

    static void trail(PoseStack poses, SubmitNodeCollector out, ShadowHookMotion action, float time, Path path) {
        float f = time * 30;
        switch (action) {
            case DRAW -> turn(poses,out,path,f,3.3f,10.1f,4.2f);
            case SPIN -> arc(poses,out,path,f,0,f,4.8f,SPIN,1,Loop.TRAIL);
            case IDLE -> {
                if (f >= 9.3f) return;
                float previous = path.at(0).turnFrame();
                if (previous < 0) return;
                Path history = t -> t < 0 ? SPIN.sample(SPIN.duration()+previous/30+t) : path.at(t);
                turn(poses,out,history,f,-4.8f,4.5f,4.8f);
            }
            case INSPECT -> {
                turn(poses,out,path,f,1.8f,8,4.8f);
                turn(poses,out,path,f,15,21,4.1f);
                turn(poses,out,path,f,27.6f,35,4.7f);
                turn(poses,out,path,f,46,62.5f,5.3f);
            }
            case HEAVY -> {
                crest(poses,out,path,f);
                arc(poses,out,path,f,28.8f,33.7f,4.75f,HEAVY,smooth((36.1f-f)/1.65f),null);
            }
            // Stop emitting before the tip changes direction. The remaining ink then
            // fades down the original stroke instead of folding back on itself.
            case SLASH, RETURN, RISE -> {
                float first = action == SLASH ? 4f : action == RETURN ? 4.15f : 4.35f;
                float last = action == RETURN ? 7.45f : action == RISE ? 6.7f : 6.35f;
                float life = action == RETURN ? 4.2f : action == RISE ? 3.75f : 3.5f;
                arc(poses,out,path,f,first,last,life,action,flash(action,f),null);
                int catchFrame = action == SLASH ? 24 : action == RETURN ? 32 : 27;
                turn(poses,out,path,f,catchFrame,catchFrame+7.5f,3.85f);
            }
            default -> {}
        }
    }

    // Frames 704–707. Keep the fork anchored to the crystal as the arm extends.
    // Fit the arc in reference pixels so the deeper wrist doesn't shrink the flare.
    private static void crest(PoseStack poses, SubmitNodeCollector out, Path path, float f) {
        if (f <= 3.25f || f >= 7.6f) return;
        var blade = path.at(f/30).blade();
        var core = blade.rotation().transform(new Vector3f(.194f,.004f,0)).add(blade.x(),blade.y(),blade.z());
        float scale = -core.z / 128.53f;
        float reach = smooth((f-3.25f)/.75f) * smooth((7.6f-f)/3.5f);
        float fade = smooth((f-3.25f)/.65f) * smooth((7.6f-f)/1.65f);
        float peak = smooth((5.1f-f)/.95f);
        out.order(3).submitCustomGeometry(poses,ShadowHookSurface.effects(),(p,v) -> {
            var outer = new Vector3f(); var inner = new Vector3f(); var axis = new Vector3f();
            float q=0, light=0;
            for (int i=0; i<=24; i++) {
                if (i>0) {
                    strand(p,v,outer,0,0,TURN,light,q,fade);
                    strand(p,v,inner,0,1,TURN,light,q,fade);
                }
                q = i/24f;
                float t = q*reach;
                outer.set(core).add(scale*t*t*(168-18*t),scale*t*(225+t*(-193+32*t)),0);
                axis.set(-225+t*(386-96*t),t*(336-54*t),0).normalize(scale*28*reach);
                outer.fma(.14f,axis);
                inner.set(outer).sub(axis);
                // The two blue prongs flare together. The dark end is part of
                // the same burst, not an older sample of a moving point.
                light = peak*smooth((.76f-q)/.44f);
                if (i>0) {
                    strand(p,v,inner,0,1,TURN,light,q,fade);
                    strand(p,v,outer,0,0,TURN,light,q,fade);
                }
            }
        });
    }

    private static void turn(PoseStack poses, SubmitNodeCollector out, Path path,
                             float frame, float first, float last, float life) {
        arc(poses,out,path,frame,first,last,life,SPIN,smooth((last+life*.69f-frame)/(life*.64f)),null);
    }

    private static void arc(PoseStack poses, SubmitNodeCollector out, Path path, float f,
                            float first, float last, float life, ShadowHookMotion action, float light, SpinTrail loop) {
        float begin = Math.max(first, f-life), end = Math.min(last, f);
        if (end-begin < .025f) return;
        int tile = action==SPIN || action==HEAVY ? TURN : CUT;
        float fade = smooth((end-begin)/.55f) * smooth((last+life-f)/(life*(tile==CUT ? .74f : .90f)));
        int steps = Math.max(9, (int)Math.ceil((end-begin)*7));
        out.order(3).submitCustomGeometry(poses, ShadowHookSurface.effects(), (p,v) -> {
            var tip = new Vector3f[steps+1];
            var normal = new Vector3f[steps+1];
            for (int i=0; i<=steps; i++) {
                float q = (float)i / steps;
                float frame = end+(begin-end)*q;
                var axis = normal[i] = new Vector3f();
                tip[i] = new Vector3f();
                // A flourish also uses the TURN tile, but only held spin repeats this path.
                if (loop != null && i > 0 && frame/30 >= ShadowHookHands.SPIN_BLEND && loop.contains(frame)) {
                    loop.sample(frame,tip[i],axis);
                    tip[i].sub(axis,axis); // Tip minus the ring center.
                } else {
                    var blade = path.at(frame/30).blade();
                    blade.rotation().transform(axis.set(TIP_X,TIP_Y,0));
                    tip[i].set(blade.x(),blade.y(),blade.z()).add(axis);
                }
                if (action==SPIN) axis.mul(.28f);
            }
            // Soften tight corners without moving either endpoint. Use distance
            // for the taper so a pause never leaves a square end on the stroke.
            var prev = new Vector3f();
            for (int pass=0; pass<3; pass++) {
                prev.set(tip[0]);
                for (int i=1; i<steps; i++) {
                    prev.add(tip[i+1]).mul(.5f);
                    var tmp = tip[i];
                    tip[i] = prev.lerp(tmp,.5f);
                    prev = tmp;
                }
            }
            // Measure the visible stroke in 320 x 180 reference pixels. A change of
            // depth alone should never make a wide spot at the tip during recovery.
            float length = 0;
            for (int i=1; i<=steps; i++) length += projectedDistance(tip[i-1],tip[i]);
            if (length<1) return;
            float width = .22f + .78f*smooth(length/75);
            float opacity = fade*smooth(length/28);
            float u=0, q=0, distance=0;
            var outer = new Vector3f(); var inner = new Vector3f();
            for (int i=0; i<=steps; i++) {
                if (i>0) {
                    strand(p,v,outer,u,0,tile,light,q,opacity);
                    strand(p,v,inner,u,1,tile,light,q,opacity);
                    distance += projectedDistance(tip[i-1],tip[i]);
                }
                q = distance/length;
                u = Math.clamp((f-end+(end-begin)*i/steps)/life,0f,1f);
                // Keep the dark body for a beat past the violet flash (582–584).
                if (tile==CUT) u *= 1.4f*u - .4f*u*u;
                var axis = normal[i];
                if (action!=SPIN) {
                    // Work in the same projected plane as the stroke. Keep the
                    // luminous side inward even when the next cut reverses direction.
                    var a = tip[Math.max(0,i-1)]; var b = tip[Math.min(steps,i+1)];
                    axis.set(b.y/b.z-a.y/a.z, a.x/a.z-b.x/b.z, 0);
                    // Frames 611–613 put ink on the left of the lift and light on the right.
                    float sign = action==SLASH ? 1 : -1;
                    // Keep the ribbon parallel and let the shader taper both ends.
                    // Varying the strip width between vertices kinks the fine line at each diagonal.
                    float span = action==SLASH ? 34 : action==RETURN ? 32 : action==RISE ? 28 : 22;
                    axis.mul(sign*span*(-tip[i].z/128.53f) / Math.max(axis.length(),.005f));
                }
                axis.mul(width);
                outer.set(tip[i]).fma(.14f,axis);
                inner.set(outer).sub(axis);
                if (i>0) {
                    strand(p,v,inner,u,1,tile,light,q,opacity);
                    strand(p,v,outer,u,0,tile,light,q,opacity);
                }
            }
        });
    }

    private static float projectedDistance(Vector3f a,Vector3f b) {
        float dx = a.x/a.z-b.x/b.z, dy = a.y/a.z-b.y/b.z;
        return 128.53f*(float)Math.sqrt(dx*dx+dy*dy);
    }

    private static void strand(PoseStack.Pose pose, VertexConsumer v, Vector3f p, float u, float row,
                               int tile, float light, float progress, float alpha) {
        v.addVertex(pose,p.x,p.y,p.z).setUv(u,row).setColor(tile/255f,light,progress,alpha);
    }

    private static void point(PoseStack.Pose pose, VertexConsumer v, float x, float y, float z,
                              float u, float row, int tile, float light, float alpha) {
        v.addVertex(pose,x,y,z).setUv(u,row).setColor(tile/255f,light,0f,alpha);
    }

    private ShadowHookFx() {}
}
