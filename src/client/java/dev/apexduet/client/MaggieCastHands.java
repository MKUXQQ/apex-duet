package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;

public final class MaggieCastHands {
    public static boolean draw(PlayerRenderState state, PoseStack poses, SubmitNodeCollector collector, float partial) {
        if (state.avatarRenderState == null) return false;
        float drillAge = HeroClient.castAge(false, partial), ballAge = HeroClient.castAge(true, partial);
        boolean drill = drillAge >= 0 && drillAge < 9, ball = ballAge >= 0 && ballAge < 13;
        if (!drill && !ball) return false;
        ball = ball && (!drill || ballAge < drillAge);
        float age = ball ? ballAge : drillAge;
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        int light = state.avatarRenderState.lightCoords;
        boolean visible = !state.avatarRenderState.isInvisible;
        float prep = step(0, ball ? 2.3f : 1.5f, age);
        float send = step(ball ? 2.3f : 1.5f, ball ? 4.1f : 3.4f, age);
        float settle = step(ball ? 7f : 5f, ball ? 13f : 9f, age);
        float x = ball ? .29f - prep*.025f - send*.19f : -.33f + prep*.12f + send*.035f;
        float y = -.51f + prep*(ball ? .39f : .29f) + send*(ball ? .16f : .035f) - settle*.72f;
        float z = -.53f - prep*.06f - send*(ball ? .36f : .15f) + settle*.19f;
        var grip = new Motion.Pose(x, y, z, 0, 0, ball ? -18f - send*23f : 18f + send*16f);
        if (visible) FirstPerson.arm(state, poses, collector, light, grip, ball, mirror);
        float release = ball ? 3.2f : 2.5f;
        if (age < release) {
            poses.pushPose();
            if (mirror) poses.scale(-1, 1, 1);
            if (ball) {
                poses.translate(x - .033f, y + .135f, z - .035f);
                poses.rotateDegrees(Axis.ZP, -16f - prep*30f);
                poses.scale(.33f, .33f, .33f);
                MaggieItemModel.drawBall(poses, collector, light, OverlayTexture.NO_OVERLAY, -1);
            } else {
                poses.translate(x, y + .051f, z - .075f);
                poses.rotateDegrees(Axis.YP, 172f + 7f*prep);
                poses.rotateDegrees(Axis.XP, -7f);
                poses.scale(.44f, .44f, .44f);
                MaggieItemModel.drawDrill(poses, collector, light, OverlayTexture.NO_OVERLAY, -1);
            }
            poses.popPose();
        }
        return true;
    }

    private static float step(float start, float end, float t) {
        float u = Math.clamp((t-start)/(end-start), 0f, 1f);
        return u*u*(3f-2*u);
    }
}
