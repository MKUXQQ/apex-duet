package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.VantageAbilities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static dev.apexduet.client.VantageRifleMotion.mix;

public final class VantageHands {
    private static final float RAD = (float)(Math.PI/180);

    public static float lensOpacity(float partial) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator() || !Heroes.state(player).vantage()
                || mc.getCameraEntity() != player || mc.gui.screen() != null) return 0;
        var gesture=VantageWhistleHands.raise(VantageWhistleHands.age(player,partial));
        return VantageRifleMotion.sample(player, partial).lens()*(1-gesture.hand());
    }

    public static float opticKick(float partial) {
        var p = Minecraft.getInstance().player;
        return p == null || !VantageClient.rifle() ? 0
                : VantageRifleMotion.kick(p.level().getGameTime(), VantageAbilities.lastShot(p), partial);
    }

    public static boolean draw(PlayerRenderState state, PoseStack poses, SubmitNodeCollector collector, float partial) {
        var p = Minecraft.getInstance().player;
        var avatar = state.avatarRenderState;
        if (p == null || avatar == null || !p.isAlive() || p.isSpectator() || !Heroes.state(p).vantage()) return false;
        var f = VantageRifleMotion.sample(p,partial);
        float whistleAge=VantageWhistleHands.age(p,partial);
        var gesture=VantageWhistleHands.raise(whistleAge);
        if (f.lift() <= .0005f) {
            if(whistleAge>=0) { VantageWhistleHands.first(state,poses,collector,gesture); return true; }
            return VantageClient.scoped();
        }
        // The opaque optic conceals the mesh only after its physical eyepiece has reached the camera.
        if (f.side() < .003f && f.lens()*(1-gesture.hand()) >= .998f) return true;

        boolean mirror = avatar.mainArm == HumanoidArm.LEFT;
        float sight = f.sight()*(1-gesture.hand()), side = f.side();
        float lowered = 1-f.lift(), swing = f.swing(), kick = f.kick();
        float walk = Math.clamp(p.walkAnimation.speed(partial),0f,1f)*(1-.94f*sight)*f.lift();
        float phase = p.walkAnimation.position(partial)*.72f;
        float stride = (float)Math.sin(phase)*walk, step = (float)Math.sin(2*phase)*walk;
        float run = f.sprint()*walk;
        float breath = (float)Math.sin((p.tickCount+(double)partial)*.102)*.0047f*(1-.72f*sight);
        float hold = f.operatingHand();
        float roll = mix(4.2f+15f*run+1.75f*stride,35f*side,sight)
                -25f*lowered+7.5f*swing-2.6f*f.settle()+kick*2.1f-hold*3.4f*(1-sight)-11*gesture.hand();
        float yaw = mix(15.5f+run*15f+1.5f*stride,0,sight)
                +36f*lowered-11f*swing+1.3f*f.settle()-.9f*kick;
        float pitch = mix(5f-9f*run+.9f*step,0,sight)
                -32f*lowered+9f*swing+2f*f.settle()+kick*(7.2f-3.9f*sight)-9*gesture.hand();
        var rifle = new Matrix4f().rotationZYX(roll*RAD,yaw*RAD,pitch*RAD).scale(.95f);
        float lensX = (mirror ? 1 : -1)*.021875f*side;
        var lens = rifle.transformPosition(new Vector3f(lensX,mix(.255f,.300625f,side),mix(.159f,-.084375f,side)));
        float x = mix(.225f+.021f*stride+.031f*run,-lens.x,sight)+.14f*lowered+.043f*swing-.009f*f.settle();
        float y = mix(-.34f+.013f*step-.069f*run+breath,mix(-.040f,-.074f,side)-lens.y,sight)-.13f*gesture.hand()
                -.49f*lowered+.069f*swing+.01f*f.settle()+.019f*kick;
        float z = mix(-.551f+.018f*stride,-.61f-lens.z,sight)+.17f*lowered-.046f*swing
                -.014f*f.settle()+.079f*kick+.010f*hold;
        rifle.setTranslation(x,y,z);
        if (!avatar.isInvisible) {
            var rear = VantageRifleMotion.rear(rifle,f,mirror);
            var fore = new Vector3f(-.366f,-.64f,-.31f).lerp(VantageRifleMotion.fore(rifle), f.support());
            fore.y += .046f*(float)Math.sin(Math.PI*f.support());
            if (whistleAge<0) FirstPerson.arm(state,poses,collector,avatar.lightCoords,wrist(rear,roll+9+hold*38),true,mirror);
            FirstPerson.arm(state,poses,collector,avatar.lightCoords,wrist(fore,roll-25+12*(1-f.support())),false,mirror);
        }
        poses.pushPose();
        if (mirror) poses.scale(-1,1,1);
        poses.mulPose(rifle);
        if (mirror) poses.scale(-1,1,1);
        VantageRifleModel.draw(poses,collector,avatar.lightCoords,OverlayTexture.NO_OVERLAY,f.slide());
        poses.popPose();
        if(whistleAge>=0) VantageWhistleHands.first(state,poses,collector,gesture);
        return true;
    }

    private static Motion.Pose wrist(Vector3f p,float twist) { return new Motion.Pose(p.x,p.y,p.z,0,0,twist); }
    private VantageHands() {}
}
