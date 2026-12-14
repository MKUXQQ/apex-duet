package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** The five 30 Hz takes are rectified along the edge, from the first notch to the bevel. */
final class GreatswordArc {
    private GreatswordArc() {}

    private static final class Material {
        static final RenderType GLOW = RenderTypes.energySwirl(
                Duet.id("textures/effect/greatsword_arc.png"), 0, 0);
    }

    private record Take(int start, int first, int count, float gain, float outerY) {}
    private static final Take DRAW = new Take(24, 0, 15, 1, .217f);
    private static final Take TURN = new Take(34, 15, 14, 1, .217f);
    private static final Take CELL = new Take(27, 29, 16, 1, .217f);
    private static final Take AFTER = new Take(51, 45, 9, .68f, .217f);
    private static final Take FRONT = new Take(208, 54, 10, 1, .174f);

    static void submit(PoseStack poses, SubmitNodeCollector out, GreatswordMotion.Clip clip, float t) {
        Take take = switch (clip) {
            case CHARGE -> DRAW;
            case TWIRL_CHARGE -> TURN;
            case CELL -> t < 1.6f ? CELL : AFTER;
            case INSPECT -> FRONT;
            default -> null;
        };
        if (take == null) return;
        float frame = t * 30 - take.start;
        float end = take == FRONT ? 12 : take.count;
        if (frame <= -1 || frame >= end) return;
        float fade = Math.min(1, Math.min(1 + frame, (end - frame) / (take == FRONT ? 4 : 2)));
        float sample = Math.clamp(frame, 0f, take.count - 1f);
        int index = (int) sample;
        float blend = sample - index;
        out.order(3).submitCustomGeometry(poses, Material.GLOW, (pose, vertices) -> {
            // Pick the camera-facing cheek once so the portion outside the blade is not doubled.
            var m = pose.pose();
            float side = m.m20()*m.m30() + m.m21()*m.m31() + m.m22()*m.m32() > 0 ? -1 : 1;
            float gain = take.gain * fade;
            draw(pose, vertices, take.first + index, gain * (1-blend), side, take.outerY);
            if (blend > 0) draw(pose, vertices, take.first + index + 1, gain * blend, side, take.outerY);
        });
    }

    private static void draw(PoseStack.Pose pose, VertexConsumer out, int index, float weight, float side, float top) {
        if (weight < 1f/255f) return;
        float u = (512 * (index % 4) + .5f) / 2048;
        float v = (160 * (index / 4) + .5f) / 2560;
        // The steel thickens from the edge into the centre. Bend the glow with that slope.
        band(pose, out, weight, side, u, v, top, top, .117f, .003f, .003f);
        band(pose, out, weight, side, u, v, top, .117f, .042f, .003f, .015f);
        band(pose, out, weight, side, u, v, top, .042f, top-.206f, .015f, .016f);
    }

    private static void band(PoseStack.Pose pose, VertexConsumer out, float weight, float side,
                             float u, float v, float top, float y0, float y1, float z0, float z1) {
        float v0 = v + (top-y0) * (159f/2560/.206f);
        float v1 = v + (top-y1) * (159f/2560/.206f);
        float end = u + 511f/2048;
        vertex(pose,out,.178f,y1,z1*side,u,v1,weight);
        vertex(pose,out,1.080f,y1,z1*side,end,v1,weight);
        vertex(pose,out,1.080f,y0,z0*side,end,v0,weight);
        vertex(pose,out,.178f,y0,z0*side,u,v0,weight);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, float weight) {
        out.addVertex(pose,x,y,z).setColor(weight,weight,weight,weight).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose,0,0,Math.signum(z));
    }
}
