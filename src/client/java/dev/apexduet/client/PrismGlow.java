package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Grip flash, inset glint and tip sparkle sampled from frames 1547, 1549 and 1552. */
final class PrismGlow {
    private PrismGlow() {}
    private static final class Material {
        static final RenderType LIGHT = RenderTypes.energySwirl(Duet.id("textures/effect/prism_kunai_glow.png"), 0, 0);
    }

    static void submit(PoseStack poses, SubmitNodeCollector out, PrismMotion action, float time) {
        // Flash as the grip closes, before the ten-frame separation of the hands.
        float phase = switch (action) {
            case DRAW, INSPECT, ROLL, CATCH -> (time - action.duration()) * 30 + 16;
            case HEAVY -> time*30-36;
            default -> -2;
        };
        out.order(4).submitCustomGeometry(poses, Material.LIGHT, (pose, vertices) -> {
            var m = pose.pose();
            float side = m.m20()*m.m30() + m.m21()*m.m31() + m.m22()*m.m32() > 0 ? -1 : 1;
            quad(pose,vertices,3,0,0,.010f*side,.031f,.031f,.52f);
            if(action==PrismMotion.HEAVY)
                quad(pose,vertices,0,0,.273f,.016f*side,.095f,.133f,pulse(time*30,8.6f,3.2f));
            if (phase <= -1 || phase >= 9) return;
            // A thin white glint crosses the inlay before the smaller spark reaches the tip.
            float u = Motion.smooth((phase-2.4f)/3.8f);
            quad(pose,vertices,0,0,.040f,.017f*side,.035f,.076f,pulse(phase,1,2.2f));
            quad(pose,vertices,1,.004f,.026f,.019f*side,.054f,.093f,pulse(phase,2.7f,3.3f));
            quad(pose,vertices,2,0,.047f+.231f*u,.016f*side,.033f,.070f,pulse(phase,5.9f,3.1f));
        });
    }

    private static float pulse(float phase, float peak, float span) {
        return Motion.smooth(Math.max(0, 1 - Math.abs(phase - peak) / span));
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer out, int tile, float x, float y,
                             float z, float w, float h, float weight) {
        if (weight < .004f) return;
        float u = (tile % 2) * .5f + .5f / 512, v = (tile / 2) * .5f + .5f / 512;
        float endU = u + 255f/512, endV = v + 255f/512;
        vertex(pose,out,x-w,y-h,z,u,endV,weight);
        vertex(pose,out,x+w,y-h,z,endU,endV,weight);
        vertex(pose,out,x+w,y+h,z,endU,v,weight);
        vertex(pose,out,x-w,y+h,z,u,v,weight);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, float weight) {
        out.addVertex(pose,x,y,z).setColor(weight,weight,weight,weight).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose,0,0,Math.signum(z));
    }
}
