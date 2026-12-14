package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/** Reconstruct the arc in the same space as the hand, including entry blends and mirroring. */
final class PrismTrail {
    interface Path { Motion.Pose at(float seconds); }
    private static final int STEPS = 24;
    private static final float TIP = .278f;
    private static final float TURN_SPAN = 2.45f, TURN_WIDTH = .094f;
    private static final class Material {
        static final RenderType ARC = RenderTypes.entityTranslucentEmissive(
                Duet.id("textures/effect/prism_kunai_trail.png"));
    }

    static void submit(PoseStack poses, SubmitNodeCollector out, PrismMotion action, float time, Path history) {
        float frame = time*30;
        switch (action) {
            case DRAW -> {
                arc(poses,out,history,frame,2,11.5f,3.4f,.096f);
                arc(poses,out,history,frame,16,19,2.4f,.050f);
            }
            case INSPECT -> {
                arc(poses,out,history,frame,4,103,TURN_SPAN,TURN_WIDTH);
                arc(poses,out,history,frame,105,108,3,.062f);
            }
            case ROLL -> {
                arc(poses,out,history,frame,12,18,3.6f,.097f);
                arc(poses,out,history,frame,20,23,3,.062f);
            }
            case SPIN -> arc(poses,out,history,frame,0,frame,TURN_SPAN,TURN_WIDTH);
            case CATCH -> {
                // Release lands on a completed revolution. Keep its last samples alive as the wrist closes.
                if (frame < TURN_SPAN) arc(poses,out,t -> PrismMotion.SPIN.at(t).pivot(),frame+9,0,9,TURN_SPAN,TURN_WIDTH);
                arc(poses,out,history,frame,2,5,3,.062f);
            }
            case SWEEP -> arc(poses,out,history,frame,5,9,3.8f,.11f);
            case RETURN -> arc(poses,out,history,frame,6,10,3.8f,.11f);
            case HEAVY -> {
                streak(poses,out,history,frame);
                arc(poses,out,history,frame,22,35.5f,3.7f,.096f);
            }
            default -> {}
        }
    }

    // The impact in 1959–1964 leaves a straight, stationary slash as the wrist
    // recoils. A strip along the blade would collapse edge-on during this move.
    private static void streak(PoseStack poses,SubmitNodeCollector out,Path history,float frame) {
        if(frame<=5.5f||frame>=13.5f)return;
        var start=history.at(4.8f/30);
        var end=history.at(Math.min(8,frame)/30);
        Vector3f head=end.rotation().transform(new Vector3f(TIP,0,0)).add(end.x(),end.y(),end.z());
        Vector3f back=start.rotation().transform(new Vector3f(TIP,0,0)).add(start.x(),start.y(),start.z());
        Vector3f delta=new Vector3f(back).sub(head);
        if(delta.lengthSquared()<1e-7f)return;
        back.fma(.42f,delta);
        Vector3f edge=new Vector3f(-delta.y,delta.x,0);
        if(edge.lengthSquared()<1e-7f)return;
        edge.normalize(.068f+.047f*Motion.smooth((frame-7)/3));
        float fade=Motion.smooth((frame-5.5f)/1.6f)*Motion.smooth((13.5f-frame)/5);
        out.order(3).submitCustomGeometry(poses,Material.ARC,(pose,v)->{
            vertex(pose,v,new Vector3f(head).fma(-.09f,edge),0,0,fade);
            vertex(pose,v,new Vector3f(head).fma(.91f,edge),0,1,fade);
            vertex(pose,v,new Vector3f(back).fma(.91f,edge),.6f,1,fade);
            vertex(pose,v,new Vector3f(back).fma(-.09f,edge),.6f,0,fade);
        });
    }

    private static void arc(PoseStack poses, SubmitNodeCollector out, Path history, float frame,
                            float start, float end, float span, float width) {
        float newest = Math.min(frame,end), oldest = Math.max(start,frame-span);
        if (newest-oldest < .03f) return;
        float fade = Motion.smooth(Math.min(1,(newest-oldest)/span));
        out.order(3).submitCustomGeometry(poses,Material.ARC,(pose,vertices)->{
            Vector3f outer = new Vector3f(), inner = new Vector3f(), axis = new Vector3f();
            float prev = 0;
            for (int i=0;i<=STEPS;i++) {
                float f = newest+(oldest-newest)*i/STEPS;
                Motion.Pose p = history.at(f/30);
                p.rotation().transform(axis.set(1,0,0));
                float u = (frame-f)/span;
                if (i>0) {
                    vertex(pose,vertices,outer,prev,0,fade);
                    vertex(pose,vertices,inner,prev,1,fade);
                }
                // The white ridge sits at v=.09. Its outer halo should extend just past the tip.
                outer.set(p.x(),p.y(),p.z()).fma(TIP+.09f*width,axis);
                inner.set(outer).fma(-width,axis);
                if (i>0) {
                    vertex(pose,vertices,inner,u,1,fade);
                    vertex(pose,vertices,outer,u,0,fade);
                }
                prev=u;
            }
        });
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer v, Vector3f p, float u, float t, float fade) {
        v.addVertex(pose,p.x,p.y,p.z).setColor(1f,1f,1f,fade).setUv(u,t)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose,0,0,1);
    }
    private PrismTrail() {}
}
