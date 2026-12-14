package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import static dev.apexduet.client.Motion.*;

public final class FirstPerson {
    private static EntityModelSet legSource;
    private static ModelPart rightLeg;
    private static ModelPart leftLeg;
    private static final ModelPart[][] arms=new ModelPart[2][2];
    private static EntityModelSet armSource;
    private static Pose previousRightBlade,previousLeftBlade;

    static void captureBlades(Clip clip,float time,int style,Pose right,Pose left){
        Pose r=weaponPose(clip,true,time,style,right);
        Pose l=weaponPose(clip,false,time,style,left);
        previousRightBlade=r;previousLeftBlade=l;
    }
    static void resetBladeEntry(){previousRightBlade=null;previousLeftBlade=null;}

    public static void draw(PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,float partial,boolean supportFree){
        var player=Minecraft.getInstance().player;
        partial=HeirloomClock.partial(player,partial);
        var clip=DuetClient.clip;
        float time=DuetClient.elapsed(player,partial);
        if(clip==Clip.DUET_RETAIL_INSPECT){
            DuetRetailInspect.draw(state,p,c,light,DuetClient.variant,time,supportFree);
            return;
        }
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        float seconds=(player.tickCount+partial)*.05f;
        boolean props=InspectProps.active(clip,time);
        p.pushPose();
        for(int hand=0;hand<2;hand++){
            boolean right=hand==1;
            if(!supportFree && !right)continue;
            Pose carrying=DuetClient.carry.pose(right,partial,seconds);
            Pose wrist=wristPose(clip,right,time,DuetClient.variant,carrying);
            if(props && clip==Clip.TOAST && right)wrist=InspectProps.capHand(wrist,time);
            if(!state.avatarRenderState.isInvisible)
                arm(state,p,c,light,wrist,right,mirror);
            p.pushPose();
            if(mirror)p.scale(-1,1,1);
            if(props){
                if(clip==Clip.TOAST && !right){
                    prop(p,c,light,Mesh.BOTTLE,InspectProps.pose(InspectProps.Part.BOTTLE,clip,time,wrist));
                    prop(p,c,light,Mesh.CORK,InspectProps.pose(InspectProps.Part.CORK,clip,time,wrist));
                }else if(clip==Clip.TOAST && InspectProps.sabre(time)){
                    Trail.submit(p,c,clip,right,time,DuetClient.variant,DuetClient.carry,partial,seconds);
                    blade(p,c,light,wrist);
                }
                else if(clip!=Clip.TOAST && right){
                    Mesh food=time<InspectProps.BITE?Mesh.FOOD:Mesh.STICKS;
                    prop(p,c,light,food,wrist);
                }
            }else {
                var weapon=weaponPose(clip,right,time,DuetClient.variant,wrist);
                if(Motion.hasTrail(clip))
                    Trail.submit(p,c,clip,right,time,DuetClient.variant,DuetClient.carry,partial,seconds);
                blade(p,c,light,weapon);
            }
            p.popPose();
        }
        if(clip==Clip.STRIKE && DuetClient.variant==9 && !state.avatarRenderState.isInvisible)
            kick(state,p,c,light,time,mirror);
        p.popPose();
    }
    public static Pose wristPose(Clip clip,boolean right,float time,int variant,Pose carrying){
        if(clip==Clip.REST)return carrying;
        if(clip==Clip.DUET_RETAIL_INSPECT)return DuetRetailInspect.wrist(variant,right,time);
        var sample=HeirloomCapture.duet(clip,right,time,variant);
        Pose wrist=sample==null?Motion.pose(clip,right,time,variant):sample.twin(right);
        float duration=Motion.duration(clip,variant);
        if(clip==Clip.DRAW)return Pose.mixShortest(wrist,carrying,smooth((time-duration)/Motion.DRAW_RECOVERY));
        float enter=smooth(time/Math.min(clip==Clip.STRIKE?.09f:.23f,duration*.22f));
        if(enter<1){
            Pose from=DuetClient.entry(right);
            wrist=Pose.mixShortest(from==null?carrying:from,wrist,enter);
        }
        return Pose.mixShortest(wrist,carrying,smooth(1-(duration-time)/Math.min(.32f,duration*.26f)));
    }
    static Pose weaponPose(Clip clip,boolean right,float time,int style,Pose wrist){
        if(clip==Clip.DUET_RETAIL_INSPECT)return DuetRetailInspect.blade(style,right,time);
        var sample=HeirloomCapture.duet(clip,right,time,style);
        float duration=Motion.duration(clip,style);
        float enter=clip==Clip.DRAW||clip==Clip.REST?1:smooth(time/Math.min(clip==Clip.STRIKE?.09f:.23f,duration*.22f));
        Pose weapon;
        if(sample==null){
            weapon=Motion.bladePose(clip,right,time,style,wrist);
        }else{
            float release=clip==Clip.DRAW?smooth((time-duration)/Motion.DRAW_RECOVERY):
                    smooth(1-(duration-time)/Math.min(.32f,duration*.26f));
            float weight=enter*(1-release);
            var palm=right?sample.main():sample.support();
            var d=sample.grip().sub(palm);
            weapon=wrist.shift(d.x*weight,d.y*weight,d.z*weight,0,0,0);
        }
        Pose last=right?previousRightBlade:previousLeftBlade;
        if(last!=null&&enter<1){
            Pose previousWrist=DuetClient.entry(right);
            if(previousWrist!=null){
                var catchRotation=previousWrist.rotation().invert().mul(last.rotation());
                var blended=wrist.rotation().mul(catchRotation.slerp(new org.joml.Quaternionf(),enter));
                var e=blended.getEulerAnglesZYX(new org.joml.Vector3f()).mul(180f/(float)Math.PI);
                weapon=new Pose(weapon.x()+(last.x()-previousWrist.x())*(1-enter),
                        weapon.y()+(last.y()-previousWrist.y())*(1-enter),
                        weapon.z()+(last.z()-previousWrist.z())*(1-enter),e.z,e.y,e.x);
            }
        }
        return weapon;
    }
    private static void kick(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,
            int light,float time,boolean mirror){
        kickNormalized(state,poses,collector,light,time/Motion.duration(Clip.STRIKE,9),mirror);
    }
    static void kickNormalized(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,
            int light,float u,boolean mirror){
        if(u<=.15f || u>=.85f)return;
        EntityModelSet models=Minecraft.getInstance().getEntityModels();
        if(legSource!=models){
            var root=models.bakeLayer(ModelLayers.PLAYER);
            rightLeg=root.getChild("right_leg");leftLeg=root.getChild("left_leg");
            rightLeg.loadPose(PartPose.ZERO);leftLeg.loadPose(PartPose.ZERO);
            legSource=models;
        }
        var avatar=state.avatarRenderState;
        var leg=mirror?leftLeg:rightLeg;
        leg.getChild(mirror?"left_pants":"right_pants").visible=mirror?avatar.showLeftPants:avatar.showRightPants;
        float lift=(float)Math.sin(Math.PI*(u-.15f)/.7f);
        var direction=new org.joml.Vector3f(-.17f*lift,-.6f+.99f*lift,-.4f-.46f*lift).normalize();
        poses.pushPose();
        if(mirror)poses.scale(-1,1,1);
        poses.translate(.14f,-.67f,-.34f);
        poses.rotate(new org.joml.Quaternionf().rotationTo(0,1,0,direction.x,direction.y,direction.z));
        if(mirror)poses.scale(-1,1,1);
        collector.submitModelPart(leg,poses,RenderTypes.entityTranslucent(avatar.skin.body().texturePath()),
                light,OverlayTexture.NO_OVERLAY,null);
        poses.popPose();
    }
    static void arm(PlayerRenderState s,PoseStack p,SubmitNodeCollector c,int light,Pose w,boolean right,boolean mirror){
        arm(s,p,c,light,ArmFrame.at(w,right,mirror),right!=mirror,.72f);
    }
    static void arm(PlayerRenderState s,PoseStack p,SubmitNodeCollector c,int light,ArmFrame f,boolean skinRight,float width){
        arm(s,p,c,light,f,skinRight,width,1.04f);
    }
    static void arm(PlayerRenderState s,PoseStack p,SubmitNodeCollector c,int light,ArmFrame f,boolean skinRight,float width,float length){
        var avatar=s.avatarRenderState;
        var models=Minecraft.getInstance().getEntityModels();
        if(armSource!=models){
            for(int slim=0;slim<2;slim++){
                var root=models.bakeLayer(slim==1?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER);
                for(int h=0;h<2;h++){
                    arms[slim][h]=root.getChild(h==1?"right_arm":"left_arm");
                    arms[slim][h].loadPose(PartPose.ZERO);
                }
            }
            armSource=models;
        }
        boolean slim=avatar.skin.model()==net.minecraft.world.entity.player.PlayerModelType.SLIM;
        var model=arms[slim?1:0][skinRight?1:0];
          model.loadPose(PartPose.ZERO);
          model.visible=true;
          model.skipDraw=false;
          var sleeve=model.getChild(skinRight?"right_sleeve":"left_sleeve");
          sleeve.resetPose();
          sleeve.visible=skinRight?avatar.showRightSleeve:avatar.showLeftSleeve;
          sleeve.skipDraw=false;
        p.pushPose();
        p.translate(f.x(),f.y(),f.z());
        p.rotate(new org.joml.Quaternionf().setFromNormalized(new org.joml.Matrix3f(
            f.xx(),f.xy(),f.xz(),f.yx(),f.yy(),f.yz(),f.zx(),f.zy(),f.zz())));
        p.scale(width,length,width);
        p.translate((skinRight?1:-1)*(slim?.5f:1f)/16f,-8.8f/16f,0);
        c.submitModelPart(model,p,RenderTypes.entityTranslucent(avatar.skin.body().texturePath()),
                light,OverlayTexture.NO_OVERLAY,null);
        p.popPose();
    }
    static org.joml.Vector3f armSocket(Pose wrist,boolean right,boolean mirror,boolean slim,boolean knife){
        var frame=ArmFrame.at(wrist,right,mirror);
        float side=(right!=mirror)?1f:-1f;
        // The distal face is at pixel 10 in both vanilla arm meshes. Touch it near the
        // exposed corner so the square hand does not hide the thin needle shaft.
        float x=side*(slim?1.25f:1.75f)*.72f/16f;
        return frame.point(x,(10f-8.8f)*1.04f/16f,(knife?2f:-1.55f)*.72f/16f);
    }
    static void blade(PoseStack p,SubmitNodeCollector c,int light,Pose w){
        p.pushPose();p.translate(w.x(),w.y(),w.z());
        p.rotateDegrees(Axis.ZP,w.angle());p.rotateDegrees(Axis.YP,w.pitch());p.rotateDegrees(Axis.XP,w.roll());
        p.scale(BLADE_SCALE,BLADE_SCALE,BLADE_SCALE);Mesh.BLADE.submit(p,c,light,OverlayTexture.NO_OVERLAY);p.popPose();
    }
    static void prop(PoseStack p,SubmitNodeCollector c,int light,Mesh mesh,Pose w){
        if(w==null)return;
        p.pushPose();p.translate(w.x(),w.y(),w.z());
        p.rotateDegrees(Axis.ZP,w.angle());p.rotateDegrees(Axis.YP,w.pitch());p.rotateDegrees(Axis.XP,w.roll());
        mesh.submit(p,c,light,OverlayTexture.NO_OVERLAY);
        p.popPose();
    }
}
