package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class SupplyThirdPerson {
    private static final RenderStateDataKey<Pose> SUPPLY_POSE=RenderStateDataKey.create(()->"apexduet:supply_pose");
    private static final RenderStateDataKey<SupplyReserveClient.UseView> ACTIVE_USE=RenderStateDataKey.create(()->"apexduet:supply_in_use");
    private static final float PALM_Y=10f/16f,PALM_Z=-1.55f/16f;

    private record Pose(SupplyHands.Frame frame,HumanoidArm active,boolean crouching,boolean slim,
                        Matrix4f toModel,Vector3f mainPalm,Vector3f secondPalm) {}

    public static void extract(Avatar avatar, AvatarRenderState state, float partial) {
        var data=(FabricRenderState)(Object)state;
        var use=avatar instanceof Player p ? SupplyReserveClient.view(p,partial) : null;
        if(use!=null || data.getData(ACTIVE_USE)!=null)data.setData(ACTIVE_USE,use);
    }

    public static void poseArms(HumanoidModel<?> model,AvatarRenderState state) {
        Pose pose=pose(state);
        if(pose==null)return;
        aim(model.getArm(pose.active),pose.active,pose.mainPalm,pose.slim,pose.frame.twist());
        var other=pose.active.getOpposite();
        aim(model.getArm(other),other,pose.secondPalm,pose.slim,-pose.frame.twist());
    }

    public static boolean heldItem(HumanoidModel<?> model,AvatarRenderState state,HumanoidArm arm,
                                   PoseStack stack,SubmitNodeCollector collector,int light) {
        Pose pose=pose(state);
        if(pose==null)return false;
        if(arm==pose.active) {
            stack.pushPose();
            model.root().translateAndRotate(stack);
            stack.mulPose(pose.toModel);
            pose.frame.submit(stack,collector,light);
            stack.popPose();
        }
        // The other hand operates the supply. Its normal item stays equipped and returns on release.
        return true;
    }

    private static Pose pose(AvatarRenderState state) {
        var data=(FabricRenderState)(Object)state;
        var use=data.getData(ACTIVE_USE);
        if(use==null || state.isSpectator)return null;
        HumanoidArm active=use.hand().asArm(state.mainArm);
        float t=use.ticks()*.05f;
        boolean slim=state.skin!=null && state.skin.model()==PlayerModelType.SLIM;
        Pose prior=data.getData(SUPPLY_POSE);
        if(prior!=null && prior.frame.kind()==use.kind() && prior.frame.time()==t && prior.active==active
                && prior.crouching==state.isCrouching && prior.slim==slim)return prior;

        var frame=SupplyHands.sample(use.kind(),t);
        float sign=active==HumanoidArm.RIGHT?-1:1;
        float crouch=state.isCrouching?3.2f/16f:0;
        var basis=new Matrix4f().translation(0,.02f+crouch,.12f).scale(sign,-1,1);
        var main=basis.transformPosition(frame.main(),new Vector3f());
        var second=basis.transformPosition(frame.second(),new Vector3f());
        float palmX=(slim?1.75f:2.75f)/16f;
        float length=(float)Math.sqrt(PALM_Y*PALM_Y+palmX*palmX+PALM_Z*PALM_Z);
        float shoulderY=2f/16f+crouch;
        var a=new Vector3f(sign*5f/16f,shoulderY,0).sub(main);
        var b=new Vector3f(-sign*5f/16f,shoulderY,0).sub(second);
        var adjustment=reach(a,b,length);
        main.add(adjustment);
        second.add(adjustment);
        basis.setTranslation(basis.m30()+adjustment.x,basis.m31()+adjustment.y,basis.m32()+adjustment.z);
        var result=new Pose(frame,active,state.isCrouching,slim,basis,main,second);
        data.setData(SUPPLY_POSE,result);
        return result;
    }

    // The closest shared translation on the two shoulder-reach spheres preserves both model contacts.
    static Vector3f reach(Vector3f a,Vector3f b,float length) {
        var axis=new Vector3f(b).sub(a);
        float distance=axis.length();
        if(distance<1e-5f) {
            var toward=new Vector3f(a).negate();
            if(toward.lengthSquared()<1e-6f)toward.set(0,0,-1);
            return new Vector3f(a).add(toward.normalize(length));
        }
        axis.div(distance);
        var mid=new Vector3f(a).add(b).mul(.5f);
        var nearest=new Vector3f(mid).negate().fma(mid.dot(axis),axis);
        if(nearest.lengthSquared()<1e-6f) {
            nearest.set(0,0,-1);
            if(Math.abs(axis.z)>.97f)nearest.set(0,1,0);
            nearest.fma(-nearest.dot(axis),axis);
        }
        float radius=(float)Math.sqrt(Math.max(0,length*length-.25f*distance*distance));
        return mid.add(nearest.normalize(radius));
    }

    static void aim(ModelPart arm,HumanoidArm side,Vector3f target,boolean slim,float twist) {
        float sign=side==HumanoidArm.RIGHT?-1:1;
        var palm=new Vector3f(sign*(slim?1.75f:2.75f)/16f,PALM_Y,PALM_Z).normalize();
        var direction=new Vector3f(target).sub(arm.x/16f,arm.y/16f,arm.z/16f).normalize();
        var angles=new Quaternionf().rotationTo(palm,direction)
                .rotateAxis((float)Math.toRadians(-sign*twist),palm).getEulerAnglesZYX(direction);
        arm.xRot=angles.x; arm.yRot=angles.y; arm.zRot=angles.z;
    }

    private SupplyThirdPerson() {}
}
