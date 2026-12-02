package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.ButterflyKnife;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** First-person playback and held equipment for the player avatar. */
public final class OctaneHands {
    private record RenderPose(boolean slim,Matrix4f knife,OctanePov.Injection injection,Matrix4f syringe,Vector3f offPalm) {}

    private static final RenderStateDataKey<RenderPose> POSE =
            RenderStateDataKey.create(() -> "apexduet:octane_hands");

    public static boolean firstKnife(PlayerRenderState state, PoseStack poses,
                                     SubmitNodeCollector collector, float partial, float swing) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        var avatar = state.avatarRenderState;
        if (avatar == null || !ButterflyKnife.held(player)) return false;
        OctanePov.knife(state, poses, collector, partial, avatar.lightCoords, avatar.mainArm == HumanoidArm.LEFT);
        return true;
    }

    /** Submit the injector independently so the main hand can still use an ordinary item. */
    public static boolean firstStim(PlayerRenderState state, PoseStack poses,
                                    SubmitNodeCollector collector, float partial) {
        return OctanePov.stim(state,poses,collector,partial);
    }
    public static boolean replacesOffhand(float partial){return OctanePov.replacesOffhand(partial);}

    public static void extract(Avatar avatar, AvatarRenderState state, float partial) {
        RenderPose pose=null;
        if(avatar instanceof Player p && p.isAlive()&&!p.isSpectator()){
            boolean slim=state.skin!=null&&state.skin.model()==PlayerModelType.SLIM;
            float sign=state.mainArm==HumanoidArm.RIGHT?-1:1;
            Matrix4f knife=ButterflyKnife.held(p)?new Matrix4f().translation(sign*(slim?.5f:1f)/16f,8.8f/16f,0)
                    .rotateY((float)Math.PI/2).rotateZ((float)Math.toRadians(-18)).scale(.72f,-.72f,.72f):null;
            var inj=Heroes.octaneVisual(p)?OctanePov.observed(p,partial):null;Matrix4f syringe=null;Vector3f palm=null;
            if(inj!=null){
                float crouch=state.isCrouching?3.2f/16:0;
                var basis=new Matrix4f().translation(0,.01f+crouch,.14f).scale(sign*.82f,-.82f,.82f);
                var shoulder=new Vector3f(-sign*5f/16,2f/16+crouch,0);
                var raw=basis.transformPosition(inj.palm(),new Vector3f());
                var dir=new Vector3f(raw).sub(shoulder);if(dir.lengthSquared()<1e-5f)dir.set(0,0,-1);
                palm=dir.normalize((float)Math.hypot(8.8f/16,(slim?.5f:1f)/16)).add(shoulder);
                syringe=new Matrix4f().translation(new Vector3f(palm).sub(raw)).mul(basis).mul(inj.model());
            }
            if(knife!=null||inj!=null)pose=new RenderPose(slim,knife,inj,syringe,palm);
        }
        ((FabricRenderState)(Object)state).setData(POSE,pose);
    }
    public static void poseArms(HumanoidModel<?> model,AvatarRenderState state){
        RenderPose pose=((FabricRenderState)(Object)state).getData(POSE);
        if(pose==null||pose.offPalm==null)return;
        var hand=state.mainArm.getOpposite();SupplyThirdPerson.aim(model.getArm(hand),hand,pose.offPalm,pose.slim,0);
    }
    public static boolean heldItem(HumanoidModel<?> model,AvatarRenderState state,HumanoidArm arm,PoseStack p,SubmitNodeCollector c,int light){
        RenderPose pose=((FabricRenderState)(Object)state).getData(POSE);
        if(pose==null)return false;boolean main=arm==state.mainArm;
        if(main?pose.knife==null:pose.syringe==null)return false;
        p.pushPose();model.root().translateAndRotate(p);
        if(main){model.getArm(arm).translateAndRotate(p);p.mulPose(pose.knife);Mesh.OCTANE_KNIFE.submit(p,c,light,OverlayTexture.NO_OVERLAY);}
        else{p.mulPose(pose.syringe);if(pose.injection.surge()){
            Mesh.OCTANE_EPIPEN_SURGE.submit(p,c,light,OverlayTexture.NO_OVERLAY);Mesh.OCTANE_EPIPEN_GLASS.submit(p,c,light,OverlayTexture.NO_OVERLAY);
        }else Mesh.OCTANE_EPIPEN_BODY.submit(p,c,light,OverlayTexture.NO_OVERLAY);}
        p.popPose();return true;
    }
    private OctaneHands(){}
}
