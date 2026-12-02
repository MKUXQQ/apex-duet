package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyReserve;
import dev.apexduet.hero.VantageWhistle;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.VantageRifleMotion.zone;

public final class VantageWhistleHands {
    private static final Mesh WHISTLE = new Mesh("vantage_whistle","vantage_whistle");
    private static final Identifier ATLAS = Duet.id("textures/item/vantage_whistle.png");
    private static final float RAD = (float)Math.PI/180;
    private record Wear(boolean slim, float age) {}
    record Raise(float hand,float lift) {}
    private record Pose(Matrix4f matrix, Vector3f hand, float grasp) {}
    private static final RenderStateDataKey<Wear> WEAR = RenderStateDataKey.create(()->"apexduet:vantage_whistle");

    static Raise raise(float age) {
        if (age < 0) return new Raise(0,0);
        return new Raise(zone(0,2.3f,age)*(1-zone(18.2f,22,age)),
                zone(1.6f,5.3f,age)*(1-zone(13.5f,19.7f,age)));
    }

    static float age(Player p,float partial) {
        return p.isUsingItem() || p.isSleeping() || SupplyReserve.active(p)!=null ? -1 : VantageWhistle.age(p,partial);
    }

    static void first(PlayerRenderState player,PoseStack poses,SubmitNodeCollector collector,Raise motion) {
        var avatar=player.avatarRenderState;
        if(avatar==null || avatar.isInvisible)return;
        boolean mirror=avatar.mainArm==HumanoidArm.LEFT;
        float lift=motion.lift();
        var rotation=new Quaternionf().rotationZYX(26*RAD,17*RAD,-68*RAD)
                .slerp(new Quaternionf().rotationZYX(-17*RAD,31*RAD,4*RAD),lift);
        var hanging=new Vector3f(.055f,-.59f,-.42f);
        var lip=new Vector3f(.009f,-.080f,-.205f);
        var grip=hanging.lerp(lip.sub(rotation.transform(new Vector3f(0,.003f,.065f))),lift);
        float arc=(float)Math.sin(lift*Math.PI);
        grip.add(.117f*arc,.048f*arc,-.083f*arc);
        var model=new Matrix4f().translation(grip).rotate(rotation);
        var palm=new Vector3f(.39f,-.68f,-.27f).lerp(grip,motion.hand());
        FirstPerson.arm(player,poses,collector,avatar.lightCoords,
                new Motion.Pose(palm.x,palm.y,palm.z,0,0,13+49*lift),true,mirror);
        poses.pushPose();
        if(mirror)poses.scale(-1,1,1);
        poses.mulPose(model);
        WHISTLE.submit(poses,collector,avatar.lightCoords,OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    public static void extract(Avatar who, AvatarRenderState state, float partial) {
        var data=(FabricRenderState)(Object)state;
        if(who instanceof Player p && p.isAlive() && !p.isSpectator() && !state.isInvisible
                && (VantageWhistle.worn(p) || VantageWhistle.age(p,partial)>=0)) {
            data.setData(WEAR,new Wear(state.skin!=null && state.skin.model()==PlayerModelType.SLIM,age(p,partial)));
        } else if(data.getData(WEAR)!=null) data.setData(WEAR,null);
    }

    private static Matrix4f basis(ModelPart part) {
        return new Matrix4f().translation(part.x/16f,part.y/16f,part.z/16f)
                .rotateZYX(part.zRot,part.yRot,part.xRot);
    }

    private static Pose pose(HumanoidModel<?> model, AvatarRenderState s,Wear wear) {
        float sign=s.mainArm==HumanoidArm.RIGHT?-1:1;
        var torso=basis(model.body);
        var head=basis(model.head);
        var motion=raise(wear.age);
        float lift=motion.lift();
        float swing=s.walkAnimationSpeed*(float)Math.sin(.61f*s.walkAnimationPos);
        float path=(float)Math.sin(lift*Math.PI);
        float pad=s.chestEquipment.isEmpty()?0:.060f;
        var chest=torso.transformPosition(new Vector3f(.014f+.022f*swing,.32f,-.199f-pad));
        var lips=head.transformPosition(new Vector3f(.029f*sign,-.132f,-.257f));
        var hang=torso.getUnnormalizedRotation(new Quaternionf()).rotateZYX((12+6*swing)*RAD,4*RAD,76*RAD);
        var blow=head.getUnnormalizedRotation(new Quaternionf()).rotateZYX(sign*13*RAD,sign*14*RAD,-5*RAD);
        var turn=hang.slerp(blow,lift);
        // Mesh local up is +Y; the vanilla avatar's model space points +Y downward.
        var offset=turn.transform(new Vector3f(0,-.003f,.065f));
        var grip=chest.lerp(lips.sub(offset),lift).add(sign*.105f*path,-.037f*path,-.083f*path);
        var matrix=new Matrix4f().translation(grip).rotate(turn).scale(1,-1,1);
        return new Pose(matrix,grip,motion.hand());
    }

    public static void poseArms(HumanoidModel<?> model, AvatarRenderState s) {
        var wear=((FabricRenderState)(Object)s).getData(WEAR);
        if(wear==null || wear.age<0)return;
        var pose=pose(model,s,wear);
        VantageAvatarHands.aim(model.getArm(s.mainArm),s.mainArm,pose.hand,wear.slim,49,pose.grasp);
    }

    public static boolean heldItem(HumanoidModel<?> model,AvatarRenderState s,HumanoidArm arm,
            PoseStack poses, SubmitNodeCollector collector,int light) {
        var wear=((FabricRenderState)(Object)s).getData(WEAR);
        if(wear==null || arm!=s.mainArm)return false;
        var p=pose(model,s,wear);
        poses.pushPose();
        model.root().translateAndRotate(poses);
        var torso=basis(model.body);
        float collar=s.chestEquipment.isEmpty()?-.136f:-.200f;
        var left=torso.transformPosition(new Vector3f(-.115f,.038f,collar));
        var right=torso.transformPosition(new Vector3f(.115f,.038f,collar));
        var eye=p.matrix.transformPosition(new Vector3f(.048f,-.001f,.005f));
        straps(poses,collector,light,left,right,eye,raise(wear.age).lift());
        poses.mulPose(p.matrix);
        WHISTLE.submit(poses,collector,light,OverlayTexture.NO_OVERLAY);
        poses.popPose();
        return wear.age>=0;
    }

    // Two narrow leather strips attach to the same actual eyelet in both poses.
    private static void straps(PoseStack poses,SubmitNodeCollector collector,int light,Vector3f left,Vector3f right,
                               Vector3f eye,float lift) {
        collector.submitCustomGeometry(poses,RenderTypes.entityCutout(ATLAS),(pose,verts)->{
            for(var collar:new Vector3f[]{left,right}) {
                var mid=new Vector3f(collar).lerp(eye,.54f).add(0,.012f+.051f*lift,-.018f);
                var points=new Vector3f[]{collar,mid,eye};
                for(int n=0;n<2;n++) {
                    var a=points[n]; var b=points[n+1]; var dir=new Vector3f(b).sub(a);
                    if(dir.lengthSquared()<1e-9f)continue;
                    var axis=new Vector3f(dir).normalize();
                    var off=new Vector3f(axis).cross(0,0,1);
                    if(off.lengthSquared()<.0001f)off=axis.cross(0,1,0,new Vector3f());
                    off.normalize(.0057f);
                    for(int side=0;side<2;side++) for(int k=0;k<4;k++) {
                        int corner=side==0?k:3-k;
                        var at=corner<2?a:b;
                        float s=corner==0||corner==3?-1:1;
                        var normal=pose.transformNormal(0,0,side==0?-1:1,new Vector3f());
                        var v=pose.pose().transformPosition(at.x+s*off.x,at.y+s*off.y,at.z+s*off.z,new Vector3f());
                        verts.addVertex(v.x,v.y,v.z,0xffb7a38f,25.5f/32,25.5f/32,OverlayTexture.NO_OVERLAY,
                                light,normal.x,normal.y,normal.z);
                    }
                }
            }
        });
    }

    private VantageWhistleHands() {}
}
