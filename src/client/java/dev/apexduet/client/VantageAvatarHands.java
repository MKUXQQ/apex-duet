package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.SupplyReserve;
import dev.apexduet.hero.VantageAbilities;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.VantageRifleMotion.mix;
import static dev.apexduet.client.VantageRifleMotion.zone;

public final class VantageAvatarHands {
    private static final float RAD=(float)(Math.PI/180);
    private record Hold(Matrix4f rifle,Vector3f rear,Vector3f fore,boolean slim,float roll,VantageRifleMotion.Frame motion) {}
    private static final RenderStateDataKey<Hold> HOLD=RenderStateDataKey.create(()->"apexduet:vantage_rifle_hold");

    public static void extract(Avatar avatar,AvatarRenderState state,float partial) {
        var data=(FabricRenderState)(Object)state;
        if(!(avatar instanceof Player p) || !p.isAlive() || state.isSpectator || SupplyReserve.active(p)!=null
                || !VantageAbilities.rifleDrawn(p) && (VantageAbilities.rifleChangedAt(p)<0
                || p.level().getGameTime()-VantageAbilities.rifleChangedAt(p)>10)) {
            if(data.getData(HOLD)!=null)data.setData(HOLD,null);
            return;
        }
        var f=VantageRifleMotion.sample(p,partial);
        if(f.lift()<.0005f) {
            if(data.getData(HOLD)!=null)data.setData(HOLD,null);
            return;
        }
        boolean slim=state.skin!=null && state.skin.model()==PlayerModelType.SLIM;
        float sign=state.mainArm==HumanoidArm.RIGHT?-1:1;
        float crouch=state.isCrouching?3.2f/16:0;
        float freed=VantageWhistleHands.raise(VantageWhistleHands.age(p,partial)).hand();
        float low=1-f.lift(), sight=f.sight()*(1-freed), swing=f.swing(), kick=f.kick();
        float walk=Math.clamp(state.walkAnimationSpeed,0f,1f)*(1-sight);
        float stride=walk*(float)Math.sin(state.walkAnimationPos*.68f);
        float run=walk*f.sprint();
        float pitch=Math.clamp(state.xRot,-85f,85f)*mix(.63f,1f,sight)+8*(1-sight)
                +29*low-9*swing+run*8-kick*5.8f+12*freed;
        float yaw=Math.clamp(state.yRot,-78f,78f)*mix(.78f,1f,sight)+sign*(25*low-8*swing+9*run);
        float roll=sign*(mix(7+11*run,34*f.side(),sight)+stride*1.7f+20*low-7*swing
                +kick*1.6f-f.operatingHand()*3*(1-sight));
        var rifle=new Matrix4f().translation(sign*(mix(.18f,.125f,sight)+.055f*low),
                        crouch+mix(.22f,.048f,sight)+.16f*low-.037f*swing-.012f*kick+.07f*freed,
                        mix(-.24f,-.30f,sight)+.09f*low-.018f*swing+.048f*kick)
                .rotateY(yaw*RAD).rotateX(pitch*RAD).rotateZ(roll*RAD).scale(1,-1,1);
        var rear=VantageRifleMotion.rear(rifle,f,false);
        var fore=VantageRifleMotion.fore(rifle);
        float shoulderY=.125f+crouch;
        float armLength=(float)Math.hypot(8.8f/16f,(slim?.5f:1f)/16f);
        var rearReach=new Vector3f(sign*5f/16f,shoulderY,0).sub(rear);
        var foreReach=new Vector3f(-sign*5f/16f,shoulderY,0).sub(fore);
        var move=SupplyThirdPerson.reach(rearReach,foreReach,armLength);
        rifle.setTranslation(rifle.m30()+move.x,rifle.m31()+move.y,rifle.m32()+move.z);
        data.setData(HOLD,new Hold(rifle,rear.add(move),fore.add(move),slim,roll,f));
    }

    public static void poseArms(HumanoidModel<?> model,AvatarRenderState state) {
        var hold=((FabricRenderState)(Object)state).getData(HOLD);
        if(hold==null)return;
        var rear=state.mainArm;
        var fore=rear.getOpposite();
        var f=hold.motion;
        aim(model.getArm(rear),rear,hold.rear,hold.slim,9+hold.roll*.42f+35*f.operatingHand(),
                zone(0,.22f,f.lift()));
        aim(model.getArm(fore),fore,hold.fore,hold.slim,-26+hold.roll*.42f,f.support());
    }

    static void aim(ModelPart arm,HumanoidArm side,Vector3f target,boolean slim,float twist,float weight) {
        if(weight<=.0001f)return;
        if(weight>=.9999f) { SupplyThirdPerson.aim(arm,side,target,slim,twist); return; }
        var from=new Quaternionf().rotationZYX(arm.zRot,arm.yRot,arm.xRot);
        SupplyThirdPerson.aim(arm,side,target,slim,twist);
        var to=new Quaternionf().rotationZYX(arm.zRot,arm.yRot,arm.xRot);
        var r=from.slerp(to,weight).getEulerAnglesZYX(new Vector3f());
        arm.xRot=r.x; arm.yRot=r.y; arm.zRot=r.z;
    }

    public static boolean heldItem(HumanoidModel<?> model,AvatarRenderState state,HumanoidArm arm,
                                   PoseStack stack,SubmitNodeCollector collector,int light) {
        var hold=((FabricRenderState)(Object)state).getData(HOLD);
        if(hold==null)return false;
        if(arm==state.mainArm) {
            stack.pushPose();
            model.root().translateAndRotate(stack);
            stack.mulPose(hold.rifle);
            VantageRifleModel.draw(stack,collector,light,OverlayTexture.NO_OVERLAY,hold.motion.slide());
            stack.popPose();
        }
        return true;
    }

    private VantageAvatarHands() {}
}
