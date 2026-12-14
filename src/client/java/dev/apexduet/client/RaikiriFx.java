package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

import static dev.apexduet.client.Motion.smooth;
import static dev.apexduet.client.RaikiriMotion.*;

final class RaikiriFx {
    interface Path { Sample at(float seconds); }
    private static final class Material {
        static final RenderType LIGHT = RenderTypes.energySwirl(Duet.id("textures/effect/raikiri_light.png"),0,0);
        static final RenderType ARC = RenderTypes.entityTranslucentEmissive(Duet.id("textures/effect/raikiri_arc.png"));
    }
    private static final float TIP = .94f;
    private static final float TURN_SPAN = 3.2f, CATCH_FRAME = 5;
    private static float curve(float x) { return .08f*x*x/(TIP*TIP); }

    private static final float TURN_WIDTH = .18f;
    private static final class Loop {
        private static final float OUTER = TIP + TURN_WIDTH*.10f, INNER = OUTER - TURN_WIDTH;
        static final SpinTrail TRAIL = new SpinTrail(SPIN.duration(), t -> SPIN.at(t).blade(),
                OUTER,curve(OUTER),INNER,curve(INNER));
    }

    // The mouth is .075 beyond the sheath pivot. Only clip the ribbon while the two
    // parts are aligned, never when the scabbard is being carried across the flat.
    private static float exposed(Sample sample,boolean free) {
        var b = sample.blade(); var s = sample.sheath();
        if (b == s) return 0;
        if (!sample.hasSheath(free)) return TIP;
        var inv = b.rotation().conjugate();
        var d = inv.transform(new Vector3f(s.x()-b.x(),s.y()-b.y(),s.z()-b.z()));
        if (d.x < 0 || d.x >= TIP || Math.abs(d.z) > .025f || Math.abs(d.y-curve(d.x)) > .03f
                || inv.mul(s.rotation()).transform(new Vector3f(1,0,0)).x < .975f) return TIP;
        return Math.min(TIP,d.x+.073f);
    }

    static void edge(PoseStack poses,SubmitNodeCollector out,RaikiriMotion action,float time,Sample sample,boolean free) {
        float frame = time*30, end = exposed(sample,free);
        if (end > .079f) {
            out.order(3).submitCustomGeometry(poses,Material.ARC,(pose,v) -> {
                float side = nearSide(pose);
                for (int i=0;i<18;i++) {
                    float a = .055f+(end-.055f)*i/18, b = .055f+(end-.055f)*(i+1)/18;
                    glow(pose,v,a,side,0); glow(pose,v,a,side,1);
                    glow(pose,v,b,side,1); glow(pose,v,b,side,0);
                }
            });
            if (action == INSPECT) {
                sweep(poses,out,end,(frame-22)/7);
                sweep(poses,out,end,(frame-66)/5);
                sweep(poses,out,end,(frame-85)/6);
            }
        }
        float since = frame - switch (action) {
            case DRAW -> 18; case INSPECT -> 114; case SLASH -> 65; case RETURN -> 66;
            case DIAGONAL -> 54; case HEAVY -> 57; default -> -30;
        };
        if (since > -1.55f && since < 13) {
            out.order(4).submitCustomGeometry(poses,Material.LIGHT,(pose,v) -> flash(pose,v,since,action==DRAW));
        }
    }

    private static float nearSide(PoseStack.Pose pose) {
        var m = pose.pose();
        return m.m20()*m.m30()+m.m21()*m.m31()+m.m22()*m.m32() > 0 ? -1 : 1;
    }
    private static void glow(PoseStack.Pose p,VertexConsumer v,float x,float side,float row) {
        float narrow = smooth((TIP-x)/.06f);
        float y = curve(x)-.021f*narrow+(row-.5f)*.116f;
        point(p,v,x,y,side*.007f,(257.5f+254*x/TIP)/512,row,.73f*smooth((x-.055f)/.038f)*(.3f+.7f*narrow));
    }
    private static void sweep(PoseStack poses,SubmitNodeCollector out,float end,float phase) {
        if (phase <= 0 || phase >= 1) return;
        float center = -.10f+1.25f*phase;
        float a = Math.max(.055f,center-.28f), b = Math.min(end,center+.28f);
        if (b <= a) return;
        out.order(4).submitCustomGeometry(poses,Material.LIGHT,(pose,v) -> {
            float z = .008f*nearSide(pose);
            for (int i=0;i<10;i++) {
                float x = a+(b-a)*i/10, next = a+(b-a)*(i+1)/10;
                wave(pose,v,x,center,z,0); wave(pose,v,x,center,z,1);
                wave(pose,v,next,center,z,1); wave(pose,v,next,center,z,0);
            }
        });
    }
    private static void wave(PoseStack.Pose p,VertexConsumer v,float x,float center,float z,float row) {
        float y = curve(x)+(.5f-row)*.047f*smooth((TIP-x)/.032f);
        float weight = .96f*smooth(1-Math.abs(x-center)/.28f);
        v.addVertex(p,x,y,z).setColor(weight,weight,weight,1).setUv(.75f+(x-center)*.35f,.215f+.070f*row)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(p,0,0,Math.signum(z));
    }

    // Keep the streak level in the camera plane even when the grip is tilted. The
    // whole burst follows the guard. Its last spark travels up the dark handle.
    private static void flash(PoseStack.Pose p,VertexConsumer v,float t,boolean draw) {
        var m = p.pose();
        Vector3f right = new Vector3f(m.m00(),m.m10(),m.m20()).normalize();
        Vector3f up = new Vector3f(m.m01(),m.m11(),m.m21()).normalize();
        Vector3f front = new Vector3f(m.m02(),m.m12(),m.m22()).normalize();
        Vector3f pivot = new Vector3f(.015f,0,0).fma(.034f,front);
        float burst = smooth((t+1.55f)/1.05f)*smooth((2.65f-t)/3);
        float line = smooth((t+1.05f)/1.1f)*smooth((4.65f-t)/3.2f);
        float size = .17f-.05f*smooth((t+.2f)/2.4f);
        sprite(p,v,right,up,pivot,0,size,size,0,burst);
        sprite(p,v,right,up,pivot,1,.27f+.054f*smooth(t/3),.023f+.031f*burst,draw?.34f:0,line);
        if (t > .25f && t < 5.6f) {
            float move = 1-(float)Math.exp(-.57f*(t-.25f));
            float light = smooth((t-.25f)/1.1f)*smooth((5.6f-t)/2.8f);
            for (int i=0;i<SHARDS.length;i++) {
                float[] shard = SHARDS[i];
                float dx = shard[0], dy = shard[1];
                if (draw) { dx += .32f*dy; dy -= .32f*shard[0]; }
                Vector3f pos = new Vector3f(pivot).fma(move*dx,right).fma(move*dy-.001f*t*t,up);
                float len = shard[2]*(1-.55f*smooth((t-2)/3));
                sprite(p,v,right,up,pos,2,.35f*len,len,shard[3]+.047f*t,light);
            }
        }
        if (t > 3.4f) {
            float u = smooth((t-3.4f)/8.1f);
            Vector3f spark = new Vector3f(-.025f-.277f*u,0,0).fma(.024f,front);
            sprite(p,v,right,up,spark,3,.041f,.041f,.08f,smooth((t-3.4f)/1.8f)*smooth((13-t)/2));
        }
    }
    private static final float[][] SHARDS = {
            {-.236f,.004f,.064f,1.57f},{-.069f,.184f,.038f,-.31f},{.06f,.092f,.031f,.91f},
            {.154f,-.046f,.024f,1.83f},{-.117f,-.079f,.029f,.91f},{.056f,.041f,.05f,1.06f}};

    private static void sprite(PoseStack.Pose p,VertexConsumer v,Vector3f right,Vector3f up,Vector3f origin,
                               int tile,float w,float h,float tilt,float light) {
        if (light < .005f) return;
        float sin = (float)Math.sin(tilt), cos = (float)Math.cos(tilt);
        float u = (tile&1)*.5f+.5f/512, t = (tile>>1)*.5f+.5f/512;
        Vector3f corner = new Vector3f();
        for (int i=0;i<4;i++) {
            boolean left = i==0 || i==3, bottom = i<2;
            float x = left ? -w : w, y = bottom ? -h : h;
            corner.set(origin).fma(x*cos+y*sin,right).fma(y*cos-x*sin,up);
            v.addVertex(p,corner.x,corner.y,corner.z).setColor(light,light,light,1)
                    .setUv(left ? u : u+255f/512,bottom ? t+255f/512 : t)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(p,0,0,1);
        }
    }
    static void trail(PoseStack poses,SubmitNodeCollector out,RaikiriMotion action,float time,Path path) {
        float f = time*30;
        switch (action) {
            case DRAW -> {
                // The first purple crescent is behind the luminous pommel, not the far end.
                arc(poses,out,path,f,3.6f,10,4.1f,-.305f,-.11f);
                arc(poses,out,path,f,9,15,3.7f,TIP,.19f);
            }
            case INSPECT -> {
                arc(poses,out,path,f,5,10,3.4f,-.305f,-.143f);
                arc(poses,out,path,f,12,23,4.7f,TIP,.225f);
                arc(poses,out,path,f,52,61,3.1f,TIP,.155f);
            }
            case SPIN -> arc(poses,out,path,f,1.9f,f,TURN_SPAN,TIP,TURN_WIDTH,Loop.TRAIL);
            case IDLE -> {
                if (f >= CATCH_FRAME+TURN_SPAN) return;
                Sample entry = path.at(0);
                if (!entry.turning()) return;
                // Before release use the preceding turn. From release onward
                // sample the actual catch, then let the ribbon age off the tip.
                float end = f < TURN_SPAN ? previousTurn(entry) : 0;
                Path history = t -> t < 0 ? SPIN.at(end+t) : path.at(t);
                arc(poses,out,history,f,-TURN_SPAN,CATCH_FRAME,TURN_SPAN,TIP,TURN_WIDTH);
            }
            case SLASH, RETURN, DIAGONAL, HEAVY -> stroke(poses,out,path,f,action.stroke());
            default -> {}
        }
    }

    // The recording leaves a luminous slit along the cutting plane. Its head
    // follows the guard, the far end stays at the point where the edge entered.
    // Sampling the subsequent wrist turn here would bend the fading slit.
    private static void stroke(PoseStack poses,SubmitNodeCollector out,Path path,float f,Stroke cut) {
        float age = f-cut.first(), tail = (f-cut.last())/cut.life();
        if (age<=0 || tail>=1) return;
        var start = path.at(cut.first()/30).blade();
        var end = path.at(Math.min(f,cut.last())/30).blade();
        var far = start.rotation().transform(new Vector3f(TIP,.08f,0)).add(start.x(),start.y(),start.z());
        var near = new Vector3f(end.x(),end.y(),end.z());
        float strength = smooth(age/.85f)*smooth((1-tail)/.92f);
        float a = (float)Math.toRadians(cut.angle());
        var normal = new Vector3f(-(float)Math.sin(a),(float)Math.cos(a),0);
        out.order(3).submitCustomGeometry(poses,Material.ARC,(pose,v) -> {
            var center = new Vector3f(); var top = new Vector3f(); var bottom = new Vector3f();
            float u = 0;
            for (int i=0;i<=16;i++) {
                float t = i/16f;
                if (i>0) {
                    point(pose,v,top.x,top.y,top.z,u,0,strength);
                    point(pose,v,bottom.x,bottom.y,bottom.z,u,1,strength);
                }
                center.set(near).lerp(far,t);
                float width = -.35f*center.z*smooth((1-t)*4)*smooth(t*10);
                top.set(center).fma(.10f*width,normal);
                bottom.set(center).fma(-.90f*width,normal);
                u = (.5f+254*(.05f+.37f*t+.54f*Math.max(0,tail)))/512;
                if (i>0) {
                    point(pose,v,bottom.x,bottom.y,bottom.z,u,1,strength);
                    point(pose,v,top.x,top.y,top.z,u,0,strength);
                }
            }
        });
    }

    private static float previousTurn(Sample entry) {
        // Local releases land on the seam. Remote views can end on the last
        // received pose instead. TWIRL's unwrapped angle decreases throughout.
        float angle = entry.blade().angle(), period = SPIN.duration();
        if (angle == SPIN.at(0).blade().angle()) return period;
        float lo = 0, hi = period;
        for (int i=0;i<16;i++) {
            float mid = (lo+hi)*.5f;
            if (SPIN.at(mid).blade().angle() > angle) lo = mid;
            else hi = mid;
        }
        return period+(lo+hi)*.5f;
    }

    private static void arc(PoseStack poses,SubmitNodeCollector out,Path path,float frame,float first,float last,
                            float span,float edge,float width) {
        arc(poses,out,path,frame,first,last,span,edge,width,null);
    }

    private static void arc(PoseStack poses,SubmitNodeCollector out,Path path,float frame,float first,float last,
                            float span,float edge,float width,SpinTrail loop) {
        float begin = Math.max(first,frame-span), end = Math.min(last,frame);
        if (end-begin < .04f) return;
        float fade = smooth((end-begin)/1.05f)*(width > .5f ? .84f : .92f);
        int steps = (int)Math.ceil((end-begin)*5);
        out.order(3).submitCustomGeometry(poses,Material.ARC,(pose,v) -> {
            Vector3f outer = new Vector3f(), inner = new Vector3f();
            float u = 0;
            for (int i=0;i<=steps;i++) {
                if (i>0) {
                    point(pose,v,outer.x,outer.y,outer.z,u,0,fade);
                    point(pose,v,inner.x,inner.y,inner.z,u,1,fade);
                }
                float f = end+(begin-end)*i/steps;
                if (loop != null && i > 0 && f/30 >= RaikiriHands.SPIN_BLEND && loop.contains(f)) {
                    loop.sample(f,outer,inner);
                } else {
                    var b = path.at(f/30).blade();
                    var rotation = b.rotation();
                    float x = edge+width*.10f, y = x-width;
                    rotation.transform(outer.set(x,edge>0 ? curve(x) : 0,0)).add(b.x(),b.y(),b.z());
                    rotation.transform(inner.set(y,edge>0 ? curve(y) : 0,0)).add(b.x(),b.y(),b.z());
                }
                u = (.5f+254*Math.clamp((frame-f)/span,0f,1f))/512;
                if (i>0) {
                    point(pose,v,inner.x,inner.y,inner.z,u,1,fade);
                    point(pose,v,outer.x,outer.y,outer.z,u,0,fade);
                }
            }
        });
    }

    private static void point(PoseStack.Pose p,VertexConsumer v,float x,float y,float z,float u,float row,float weight) {
        v.addVertex(p,x,y,z).setColor(1f,1f,1f,weight).setUv(u,(.5f+255*row)/256)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(p,0,0,1);
    }
    private RaikiriFx() {}
}
