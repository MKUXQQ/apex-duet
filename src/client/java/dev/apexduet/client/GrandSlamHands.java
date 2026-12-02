package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.joml.Vector3f;
import static dev.apexduet.client.GrandSlamMotion.*;

public final class GrandSlamHands {
    private static final Random RANDOM=new Random();
    private static LocalPlayer owner;
    private static boolean held,first,ground,crouched,swinging;
    private static int drawTick,draw,attackTick,attack,landTick,sprintTick,slideTick;
    private static float lastSwing,entered;
    private static long currentAction;
    private static int lastFrameTick;
    private static HeirloomCapture.Sample last,entry;

    public static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(p==null){owner=null;held=false;return;}
        if(mc.isPaused())return;
        int now=p.tickCount;
        boolean low=p.isCrouching()||p.isShiftKeyDown();
        if(owner!=p){
            owner=p; held=false; first=true; ground=p.onGround(); crouched=low;
            attackTick=landTick=sprintTick=slideTick=-10000;
            swinging=false; last=entry=null; currentAction=Long.MIN_VALUE;
        }
        if(p.onGround()&&!ground)landTick=now;
        ground=p.onGround();
        if(p.isSprinting())sprintTick=now;
        if(low&&!crouched&&now-sprintTick<5)slideTick=now;
        crouched=low;
        if(!p.getMainHandItem().is(Duet.GRAND_SLAM)){
            held=false;swinging=false;return;
        }
        if(!held){
            drawTick=now;attackTick=-10000;
            if(first||now-landTick<=6)draw=0;
            else if(p.isSprinting())draw=6+RANDOM.nextInt(5);
            else draw=1+RANDOM.nextInt(5);
            first=false;held=true;
            HeirloomAudio.batDraw(draw);
        }
        var anim=p.getCurrentSwing();
        boolean active=p.isSwinging()&&anim!=null&&anim.hand()==InteractionHand.MAIN_HAND;
        float progress=p.getSwingAnimation(1);
        if(active&&(!swinging||progress+.025f<lastSwing)&&attackTick!=now)strike(mc,p);
        swinging=active;lastSwing=progress;
    }
    private static void strike(Minecraft mc,LocalPlayer p){
        attackTick=p.tickCount;
        if(mc.hitResult instanceof BlockHitResult hit&&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock)attack=11;
        else if(!p.onGround())attack=10;
        else if(p.tickCount-slideTick<12)attack=9;
        else if(crouched)attack=5;
        else if(p.isSprinting())attack=6+RANDOM.nextInt(3);
        else attack=RANDOM.nextInt(5);
        if(DuetClient.isGrandSlamInspecting())DuetClient.stopInspect();
        HeirloomAudio.batStrike(attack);
    }
    static Vector3f socket(Pose pose,float modelY){
        return pose.rotation().transform(new Vector3f(0,(modelY/48f-GRIP_Y)*SCALE,0)).add(pose.x(),pose.y(),pose.z());
    }
    private static int locomotion(LocalPlayer p){
        if(!p.onGround()){
            if(crouched)return p.isSprinting()?GrandSlamRetail.CROUCH_AIR_SPRINT:GrandSlamRetail.CROUCH_AIR;
            return p.isSprinting()?GrandSlamRetail.AIR_SPRINT:GrandSlamRetail.AIR;
        }
        if(crouched)return GrandSlamRetail.CROUCH;
        return p.isSprinting()?GrandSlamRetail.SPRINT:GrandSlamRetail.IDLE;
    }
    private static void arm(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,int light,
                            Vector3f point,boolean right,boolean mirror,float roll){
        FirstPerson.arm(state,poses,collector,light,new Motion.Pose(point.x,point.y,point.z,0,0,roll),right,mirror);
    }
    private static HeirloomCapture.Sample blend(HeirloomCapture.Sample a,HeirloomCapture.Sample b,float f){
        return new HeirloomCapture.Sample(new Vector3f(a.main()).lerp(b.main(),f),new Vector3f(a.support()).lerp(b.support(),f),
                new Vector3f(a.grip()).lerp(b.grip(),f),a.orientation().slerp(b.orientation(),f,new org.joml.Quaternionf()));
    }
    public static void draw(PlayerRenderState state,PoseStack stack,SubmitNodeCollector collector,int light,
                            float partial,float swing,float height,boolean supportFree,boolean stowing){
        Minecraft mc=Minecraft.getInstance();var p=mc.player;
        if(p==null)return;
        if(owner!=p||!held&&!stowing)tick(mc);
        if(swing>0&&!swinging&&!stowing&&p.tickCount-attackTick>3&&p.isSwinging()){
            var anim=p.getCurrentSwing();
            if(anim!=null&&anim.hand()==InteractionHand.MAIN_HAND){strike(mc,p);swinging=true;lastSwing=swing;}
        }
        float clock=(p.tickCount+partial)*.05f;
        int group=GrandSlamRetail.MOVE,style=locomotion(p),start=0;
        if(stowing){
            style=GrandSlamRetail.HOLSTER;
        }else if(DuetClient.isGrandSlamInspecting()){
            group=GrandSlamRetail.INSPECT;style=DuetClient.variant;start=DuetClient.start;
        }else if((p.tickCount-attackTick+partial)*.05f<GrandSlamRetail.duration(GrandSlamRetail.HIT,attack)){
            group=GrandSlamRetail.HIT;style=attack;start=attackTick;
        }else if(attackTick<drawTick&&(p.tickCount-drawTick+partial)*.05f<GrandSlamRetail.duration(GrandSlamRetail.DRAW,draw)){
            group=GrandSlamRetail.DRAW;style=draw;start=drawTick;
        }
        long action=((long)start<<8)|(group<<4)|style;
        if(action!=currentAction){
            currentAction=action;
            entry=p.tickCount-lastFrameTick<=2?last:null;
            entered=clock;
        }
        float t=group==GrandSlamRetail.MOVE?clock-entered:(p.tickCount-start+partial)*.05f;
        if(stowing)t=height*GrandSlamRetail.duration(group,style);
        var sample=GrandSlamRetail.sample(group,style,t);
        if(entry!=null){
            float factor=ease(0,group==GrandSlamRetail.MOVE?.105f:.075f,clock-entered);
            if(factor<1)sample=blend(entry,sample,factor); else entry=null;
        }
        last=sample;lastFrameTick=p.tickCount;
        Pose rig=sample.bat();
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        if(!state.avatarRenderState.isInvisible){
            arm(state,stack,collector,light,sample.main(),true,mirror,rig.twist());
            if(supportFree)arm(state,stack,collector,light,sample.support(),false,mirror,-rig.twist()*.42f);
        }
        stack.pushPose();
        if(mirror)stack.scale(-1,1,1);
        int variant=group==GrandSlamRetail.INSPECT?style:-1;
        GrandSlamProps.weapon(stack,collector,light,rig,variant,t,clock,group!=GrandSlamRetail.MOVE,
                group==GrandSlamRetail.DRAW&&draw==0?window(.51f,.75f,1.18f,1.55f,t):0);
        if(variant>=0)GrandSlamProps.inspection(stack,collector,light,variant,t,rig);
        if(group==GrandSlamRetail.HIT)GrandSlamProps.sweep(stack,collector,attack,t);
        stack.popPose();
    }
    private GrandSlamHands(){}
}
