package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyItem.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class SupplyHands {
    private static final float RAD=(float)Math.PI/180;
    private static final RenderType ARC=RenderTypes.entityTranslucentEmissive(Duet.id("textures/item/supply_atlas.png"));

    record Frame(Kind kind,float time,float end,SupplyItemModel model,Matrix4f body,
                 Matrix4f mechanism,Matrix4f tool,Vector3f main,Vector3f second,float twist) {
        void submit(PoseStack stack,SubmitNodeCollector collector,int light) {
            stack.pushPose();
            stack.mulPose(body);
            model.draw(stack,collector,light,OverlayTexture.NO_OVERLAY,mechanism,tool);
            if(kind.shield) arcs(stack,collector,model,time,end);
            stack.popPose();
        }
    }

    public static boolean draw(PlayerRenderState state, PoseStack stack, SubmitNodeCollector collector, float partial) {
        var player=Minecraft.getInstance().player;
        if (state.avatarRenderState==null) return false;
        var use=SupplyReserveClient.view(player,partial);
        if (use==null) return false;
        Kind kind=use.kind();
        float end=kind.ticks*.05f;
        float t=use.ticks()*.05f;
        boolean mirror=(state.avatarRenderState.mainArm==HumanoidArm.LEFT) != (use.hand()==InteractionHand.OFF_HAND);
        Frame frame=sample(kind,t);
        if (!state.avatarRenderState.isInvisible) {
            int light=state.avatarRenderState.lightCoords;
            float armWeight=ease(0,.30f,t)*(1-ease(end-.21f,end,t));
            var main=frame.main.lerp(new Vector3f(.48f,-.63f,-.45f),1-armWeight);
            var second=frame.second.lerp(new Vector3f(-.48f,-.63f,-.45f),1-armWeight);
            arm(state,stack,collector,light,wrist(main,frame.twist),true,mirror);
            arm(state,stack,collector,light,wrist(second,-frame.twist),false,mirror);
        }
        stack.pushPose();
        if(mirror)stack.scale(-1,1,1);
        frame.submit(stack,collector,state.avatarRenderState.lightCoords);
        stack.popPose();
        return true;
    }

    static Frame sample(Kind kind,float t) {
        float end=kind.ticks*.05f;
        var model=SupplyItemModel.model(kind);
        var mechanism=model.moving(false,t);
        var tool=model.moving(true,t);
        Vector3f main,second;
        Matrix4f body;
        float appear=ease(0,.35f,t), leave=ease(end-.22f,end,t);
        float lift=-.36f*(1-appear)-.29f*leave;
        float breath=.008f*(float)Math.sin(3.2f*t)*appear*(1-leave);
        float twist;
        if (kind.shield) {
            boolean large=kind==Kind.SHIELD_BATTERY;
            float pull=ease(.30f,.80f,t)*(1-ease(end-.36f,end-.12f,t));
            float charge=ease(.65f,.96f,t)*(1-ease(end-.4f,end-.20f,t));
            float pulse=(float)Math.sin(t*23)*charge;
            body=rig(.11f, (large?-.282f:-.255f)+lift+breath+.003f*pulse,large?-.75f:-.68f,
                    43+13*pull+1.4f*pulse,-14+8*pull,-13-5*pull,large?.89f:.98f);
            main=model.contact(0,body,null);
            second=model.contact(1,body,mechanism);
            second.lerp(new Vector3f(-.36f,-.54f,-.44f),1-ease(.06f,.39f,t));
            twist=26*pull;
        } else if (kind==Kind.SYRINGE) {
            float press=ease(.38f,.85f,t)*(1-ease(end-.53f,end-.19f,t));
            float push=ease(.85f,end-.57f,t);
            body=rig(.226f-.245f*press,-.278f+lift+.102f*press+breath,-.61f-.102f*press,
                    -18-43*press,17+5*press,-5+7*press,.95f);
            main=model.contact(0,body,null);
            var tip=model.contact(2,body,mechanism);
            second=new Vector3f(-.38f,-.48f,-.44f).lerp(
                    new Vector3f(tip).add(-.065f,.017f,-.066f),ease(.10f,.64f,t));
            twist=-45*press;
        } else {
            float take=ease(.88f,1.48f,t)*(1-ease(end-1.35f,end-.6f,t));
            float tilt=ease(.24f,.80f,t)*(1-ease(end-.7f,end-.22f,t));
            body=rig(-.125f-.045f*take,-.39f+lift+breath-.012f*take,-.72f-.042f*take,
                    -7-8*tilt,6+4*tilt,18+7*tilt,.84f);
            var catchLid=model.contact(3,body,mechanism);
            var gripPen=model.contact(4,body,tool);
            main=new Vector3f(catchLid).lerp(gripPen,ease(.68f,1.22f,t)*(1-ease(end-.72f,end-.30f,t)));
            second=model.contact(1,body,null);
            var injection=model.contact(5,body,tool);
            second.lerp(new Vector3f(injection).add(-.068f,.01f,-.07f),
                    ease(1.45f,2.06f,t)*(1-ease(end-1.46f,end-.96f,t)));
            twist=22*take;
        }
        return new Frame(kind,t,end,model,body,mechanism,tool,main,second,twist);
    }

    private static Motion.Pose wrist(Vector3f v,float angle) { return new Motion.Pose(v.x,v.y,v.z,0,0,angle); }
    private static void arm(PlayerRenderState state,PoseStack stack,SubmitNodeCollector collector,int light,
                            Motion.Pose target,boolean right,boolean mirror){
        var basis=ArmFrame.at(target,right,mirror);
        boolean slim=state.avatarRenderState.skin.model()==net.minecraft.world.entity.player.PlayerModelType.SLIM;
        float side=right!=mirror?1:-1;
        var socket=basis.point(side*(slim?1.25f:1.75f)*.72f/16f,1.2f*1.04f/16f,-1.55f*.72f/16f);
        float dx=(mirror?-target.x():target.x())-socket.x,dy=target.y()-socket.y,dz=target.z()-socket.z;
        var seated=new ArmFrame(basis.x()+dx,basis.y()+dy,basis.z()+dz,basis.xx(),basis.xy(),basis.xz(),
                basis.yx(),basis.yy(),basis.yz(),basis.zx(),basis.zy(),basis.zz());
        FirstPerson.arm(state,stack,collector,light,seated,right!=mirror,.72f);
    }
    private static float ease(float a,float b,float t) {
        float u=Math.clamp((t-a)/(b-a),0f,1f);
        return u*u*(3-2*u);
    }
    private static Matrix4f rig(float x,float y,float z,float roll,float yaw,float pitch,float scale) {
        return new Matrix4f().translation(x,y,z).rotateZYX(roll*RAD,yaw*RAD,pitch*RAD).scale(scale);
    }
    private static void arcs(PoseStack stack,SubmitNodeCollector c,SupplyItemModel model,float t,float end) {
        float power=ease(.56f,.85f,t)*(1-ease(end-.38f,end-.13f,t));
        if(power<.005f)return;
        float y=model.arcHeight();
        float radius=model.arcRadius();
        c.submitCustomGeometry(stack,ARC,(pose,v)->{
            for(int branch=0;branch<3;branch++){
                float angle=2.0944f*branch+t*.85f;
                float lastX=0,lastY=0,lastZ=0;
                for(int i=0;i<=7;i++) {
                    float s=i/7f, mask=(float)Math.sin(Math.PI*s);
                    float a=angle+s*.58f+mask*.11f*(float)Math.sin(t*31+branch*2.5f+i*2.9f);
                    float r=radius*(1-.30f*s)+mask*.011f*(float)Math.sin(i*6.8f-t*18);
                    float x=(float)Math.cos(a)*r,z=(float)Math.sin(a)*r;
                    float yy=y+(.042f+.16f*power)*s+mask*.017f*(float)Math.cos(t*22+i*4.3+branch);
                    if(i>0) {
                        arcSegment(pose,v,lastX,lastY,lastZ,x,yy,z,a,.008f,power*.5f,88,137,255);
                        arcSegment(pose,v,lastX,lastY,lastZ,x,yy,z,a,.0038f,power,183,240,255);
                    }
                    lastX=x; lastY=yy; lastZ=z;
                }
            }
        });
    }
    private static void arcSegment(PoseStack.Pose p,VertexConsumer v,float x,float y,float z,float X,float Y,float Z,
                                   float a,float width,float alpha,int r,int g,int b) {
        float dx=-(float)Math.sin(a)*width,dz=(float)Math.cos(a)*width;
        int opacity=Math.round(235*alpha);
        vertex(p,v,x-dx,y,z-dz,r,g,b,opacity); vertex(p,v,x+dx,y,z+dz,r,g,b,opacity);
        vertex(p,v,X+dx,Y,Z+dz,r,g,b,opacity); vertex(p,v,X-dx,Y,Z-dz,r,g,b,opacity);
    }
    private static void vertex(PoseStack.Pose p,VertexConsumer v,float x,float y,float z,int r,int g,int b,int a) {
        v.addVertex(p,x,y,z).setColor(r,g,b,a).setUv(.96875f,.84375f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(p,0,1,0);
    }

    private SupplyHands() {}
}
