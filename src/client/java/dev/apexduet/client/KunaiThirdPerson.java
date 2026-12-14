package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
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

/** Places native camera-space knife and palms in the rendered player's model space. */
public final class KunaiThirdPerson {
    private static final RenderStateDataKey<Source> SOURCE=RenderStateDataKey.create(()->"apexduet:kunai_source");
    private static final RenderStateDataKey<Placement> PLACEMENT=RenderStateDataKey.create(()->"apexduet:kunai_placement");
    private record Source(KunaiRemoteActions.View view,HumanoidArm main,boolean slim,boolean supportFree){}
    private record Placement(Source source,Matrix4f basis,Vector3f mainPalm,Vector3f supportPalm){}

    static HeirloomThirdPerson.RigPose rigPose(AvatarRenderState state){
        Source source=((FabricRenderState)(Object)state).getData(SOURCE);
        if(source==null)return null;
        return new HeirloomThirdPerson.RigPose(rigFrame(source.view.sample()),
                rigFrame(KunaiMotion.clip("idle").sample(0)),source.main,source.supportFree);
    }
    static HeirloomThirdPerson.Frame rigFrame(KunaiMotion.Sample sample){
        return new HeirloomThirdPerson.Frame(new Vector3f(sample.right().joint()),new Vector3f(sample.left().joint()),
                KunaiHands.armFrame(sample.right(),true,false,false),
                KunaiHands.armFrame(sample.left(),false,false,false),(stack,out,light,free,hand)->{});
    }

    public static void extract(Avatar avatar,AvatarRenderState state,float partial){
        var data=(FabricRenderState)(Object)state;
        Source source=null;
        if(avatar instanceof Player player&&player.isAlive()&&!player.isSpectator()&&!player.isSleeping()&&!player.isUsingItem()
                &&player.getMainHandItem().is(Duet.WRAITH_KUNAI)
                &&SupplyReserveClient.view(player,partial)==null){
            boolean slim=state.skin!=null&&state.skin.model()==PlayerModelType.SLIM;
            source=new Source(KunaiRemoteActions.view(player,partial),state.mainArm,slim,
                    player.getOffhandItem().isEmpty());
        }
        data.setData(SOURCE,source);data.setData(PLACEMENT,null);
    }

    public static void poseArms(HumanoidModel<?> model,AvatarRenderState state){
        if(HeroAvatarRenderer.customBody(state))return;
        Placement pose=place(model,state);
        if(pose==null)return;
        Source source=pose.source;
        aim(model.getArm(source.main),source.main,pose.mainPalm,
                source.view.sample().right(),pose.basis,source.slim,true,source.main==HumanoidArm.LEFT);
        if(source.supportFree){
            HumanoidArm other=source.main.getOpposite();
            aim(model.getArm(other),other,pose.supportPalm,
                    source.view.sample().left(),pose.basis,source.slim,false,source.main==HumanoidArm.LEFT);
        }
        float kick=kickWeight(source.view.action(),source.view.time());
        if(kick>0){
            ModelPart leg=source.main==HumanoidArm.RIGHT?model.rightLeg:model.leftLeg;
            ModelPart support=source.main==HumanoidArm.RIGHT?model.leftLeg:model.rightLeg;
            leg.xRot+=( -1.42f-leg.xRot)*kick;
            leg.zRot+=(source.main==HumanoidArm.RIGHT?.12f:-.12f)*kick;
            support.xRot+=(.12f-support.xRot)*kick;
        }
    }

    /** Retarget the dedicated kunai hand track onto the custom Apex body skeleton. */
    static Quaternionf armRotation(AvatarRenderState state,HumanoidArm arm,Vector3f direction){
        var data=(FabricRenderState)(Object)state;
        Source source=data.getData(SOURCE);
        if(source==null||state.isSpectator)return null;
        if(arm!=source.main&&!source.supportFree)return null;
        return resolveCustomArmRotation(arm,source.main,source.slim,source.view.sample(),direction);
    }

    static Quaternionf resolveCustomArmRotation(HumanoidArm arm,HumanoidArm mainArm,boolean slim,
                                                KunaiMotion.Sample sample,Vector3f direction){
        boolean main=arm==mainArm;
        KunaiMotion.Hand hand=main?sample.right():sample.left();
        ArmFrame frame=KunaiHands.armFrame(hand,main,mainArm==HumanoidArm.LEFT,slim);
        if(frame!=null&&mainArm==HumanoidArm.LEFT){
            // Undo the left-main-arm reflection before the avatar basis is applied.
            frame=new ArmFrame(frame.x(),frame.y(),frame.z(),-frame.xx(),frame.xy(),frame.xz(),
                    frame.yx(),frame.yy(),frame.yz(),frame.zx(),frame.zy(),frame.zz());
        }
        return frame==null?null:HeirloomThirdPerson.resolveArmRotation(arm,direction,frame,slim,mainArm);
    }

    static boolean customArmPoseSupported(){return true;}

    public static boolean heldItem(HumanoidModel<?> model,AvatarRenderState state,HumanoidArm arm,
                                   PoseStack stack,SubmitNodeCollector out,int light){
        if(PathfinderNativeProps.deploying(state))return true;
        // Recompute after the Apex body rig has been evaluated so the knife follows
        // the selected hero's animated prop-hand socket rather than a cached vanilla wrist.
        Source source=((FabricRenderState)(Object)state).getData(SOURCE);
        if(source!=null&&HeroAvatarRenderer.customBody(state)){
            if(arm!=source.main)return false;
            var sample=source.view.sample();
            var socket=new Matrix4f();
            if(!HeroAvatarRenderer.heirloomSocket(state,arm,KunaiHands.armFrame(sample.right(),true,false,false),
                    sample.right().joint(),socket))return false;
            stack.pushPose();model.root().translateAndRotate(stack);stack.mulPose(socket);
            KunaiItemModel.draw(stack,out,sample,source.view.action(),source.view.time(),light);
            stack.popPose();return true;
        }
        Placement pose=place(model,state,true);
        if(pose==null||arm!=pose.source.main)return false;
        stack.pushPose();
        model.root().translateAndRotate(stack);
        stack.mulPose(pose.basis);
        var view=pose.source.view;
        // knife is already def_magazine's world transform; the weapon matrix is not its parent.
        KunaiItemModel.draw(stack,out,view.sample(),view.action(),view.time(),light);
        stack.popPose();
        return true;
    }

    private static Placement place(HumanoidModel<?> model,AvatarRenderState state){
        return place(model,state,false);
    }
    private static Placement place(HumanoidModel<?> model,AvatarRenderState state,boolean refresh){
        var data=(FabricRenderState)(Object)state;
        Source source=data.getData(SOURCE);
        if(source==null||state.isSpectator)return null;
        Placement previous=data.getData(PLACEMENT);
        if(previous!=null&&!refresh)return previous;
        float sign=source.main==HumanoidArm.RIGHT?-1:1;
        var basis=new Matrix4f().translation(0,.02f,.12f).scale(sign,-1,1);
        var main=basis.transformPosition(source.view.sample().right().joint(),new Vector3f());
        var support=basis.transformPosition(source.view.sample().left().joint(),new Vector3f());
        Vector3f adjustment;
        var socket=new Matrix4f();
        var mainArm=model.getArm(source.main);
        var shoulder=new Vector3f(mainArm.x/16f,mainArm.y/16f,mainArm.z/16f);
        adjustment=HeirloomThirdPerson.translationToWrist(main,shoulder,source.main,source.slim);
        main.add(adjustment);support.add(adjustment);
        basis.setTranslation(basis.m30()+adjustment.x,basis.m31()+adjustment.y,basis.m32()+adjustment.z);
        var result=new Placement(source,basis,main,support);
        data.setData(PLACEMENT,result);return result;
    }

    private static void aim(ModelPart arm,HumanoidArm side,Vector3f target,KunaiMotion.Hand hand,
                            Matrix4f basis,boolean slim,boolean main,boolean mirror){
        float sign=side==HumanoidArm.RIGHT?-1:1;
        var palm=new Vector3f(sign*(slim?1.75f:2.75f)/16f,10f/16f,-1.55f/16f).normalize();
        var direction=new Vector3f(target).sub(arm.x/16f,arm.y/16f,arm.z/16f);
        if(direction.lengthSquared()<1e-8f)return;
        direction.normalize();
        var rotation=new Quaternionf().rotationTo(palm,direction);
        var authored=authoredXAxis(hand,main,mirror,slim,basis);
        if(authored==null)return;
        authored.fma(-authored.dot(direction),direction);
        var current=rotation.transform(new Vector3f(1,0,0));
        current.fma(-current.dot(direction),direction);
        if(authored.lengthSquared()>1e-8f&&current.lengthSquared()>1e-8f){
            authored.normalize();current.normalize();
            float twist=(float)Math.atan2(direction.dot(new Vector3f(current).cross(authored)),current.dot(authored));
            rotation.rotateAxis(twist,palm);
        }
        var angles=rotation.getEulerAnglesZYX(new Vector3f());
        arm.xRot=angles.x;arm.yRot=angles.y;arm.zRot=angles.z;
    }

    static Vector3f authoredXAxis(KunaiMotion.Hand hand,boolean main,boolean mirror,boolean slim,Matrix4f basis){
        ArmFrame frame=KunaiHands.armFrame(hand,main,mirror,slim);
        if(frame==null)return null;
        // armFrame already mirrors the skin. Undo its position reflection before the model basis.
        return basis.transformDirection(new Vector3f(mirror?-frame.xx():frame.xx(),frame.xy(),frame.xz()));
    }

    static float kickWeight(KunaiMotion.Clip action,float time){
        if(action==null||!action.name().equals("melee_doorKick"))return 0;
        float t=Math.clamp(time/action.duration(),0f,1f);
        return smooth(t/.34f)*(1-smooth((t-.48f)/.42f));
    }
    private static float smooth(float t){float x=Math.clamp(t,0f,1f);return x*x*(3-2*x);}

    private KunaiThirdPerson(){}
}
