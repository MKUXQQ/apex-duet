package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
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
    private static final HeirloomDrawBag DRAWS=new HeirloomDrawBag(1,10);
    private static LocalPlayer owner;
    private static boolean held,first,crouched,swinging;
    private static int drawTick,draw,attackTick,attack,sprintTick,slideTick,queuedDrawAttack=-1;
    private static float lastSwing,entered;
    private static long currentAction;
    private static int lastFrameTick;
    private static HeirloomCapture.Sample last,entry;
    private static int demoGroup=-1,demoStyle,demoStart;

    public static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(p==null){owner=null;held=false;queuedDrawAttack=-1;demoGroup=-1;return;}
        if(mc.isPaused())return;
        int now=p.tickCount;
        boolean low=p.isCrouching()||p.isShiftKeyDown();
        if(owner!=p){
            owner=p; held=false; first=true; crouched=low;
            attackTick=sprintTick=slideTick=-10000;
            queuedDrawAttack=-1;DRAWS.reset();
            swinging=false; last=entry=null; currentAction=Long.MIN_VALUE;
            demoGroup=-1;
        }
        if(p.isSprinting())sprintTick=now;
        if(low&&!crouched&&now-sprintTick<5)slideTick=now;
        crouched=low;
        if(!p.getMainHandItem().is(Duet.GRAND_SLAM)){
            held=false;swinging=false;queuedDrawAttack=-1;demoGroup=-1;return;
        }
        if(!held){
            drawTick=now;attackTick=-10000;queuedDrawAttack=-1;
            draw=first?0:DRAWS.next(RANDOM::nextInt);
            first=false;held=true;
            HeirloomAudio.batDraw(draw);
        }
        if(demoGroup>=0){
            if(demoPlaying(p,0)){
                var anim=p.getCurrentSwing();
                swinging=p.isSwinging()&&anim!=null&&anim.hand()==InteractionHand.MAIN_HAND;
                lastSwing=p.getSwingAnimation(1);
                return;
            }
            demoGroup=-1;
        }
        if(mc.gui.screen()!=null||mc.gui.overlay()!=null)queuedDrawAttack=-1;
        if(queuedDrawAttack>=0&&!drawing(p)&&!striking(p)){
            int style=queuedDrawAttack;queuedDrawAttack=-1;startStrike(p,style);
        }
        var anim=p.getCurrentSwing();
        boolean active=p.isSwinging()&&anim!=null&&anim.hand()==InteractionHand.MAIN_HAND;
        float progress=p.getSwingAnimation(1);
        if(mc.gui.screen()==null&&mc.gui.overlay()==null&&active&&(!swinging||progress+.025f<lastSwing)&&attackTick!=now)strike(mc,p);
        swinging=active;lastSwing=progress;
    }
    private static void strike(Minecraft mc,LocalPlayer p){
        if(demoPlaying(p,0))return;
        int style;
        if(mc.hitResult instanceof BlockHitResult hit&&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock)style=11;
        else if(!p.onGround())style=10;
        else if(p.tickCount-slideTick<12)style=9;
        else if(crouched)style=5;
        else if(p.isSprinting())style=6+RANDOM.nextInt(3);
        else style=RANDOM.nextInt(5);
        if(drawing(p)||striking(p)){queuedDrawAttack=style;return;}
        startStrike(p,style);
    }
    private static void startStrike(LocalPlayer p,int style){
        demoGroup=-1;
        attackTick=p.tickCount;attack=style;
        HeirloomCombatClient.begin(p,dev.apexduet.hero.HeroActionCatalog.Weapon.GRAND_SLAM,Action.ATTACK,style,attackTick,0);
        if(DuetClient.isGrandSlamInspecting())DuetClient.stopInspect();
        HeirloomAudio.batStrike(attack);
    }
    static boolean drawing(LocalPlayer p){
        return p!=null&&p.getMainHandItem().is(Duet.GRAND_SLAM)&&(owner!=p||!held
                ||demoPlaying(p,0)
                ||attackTick<drawTick&&(p.tickCount-drawTick)*.05f<GrandSlamRetail.duration(GrandSlamRetail.DRAW,draw));
    }
    private static boolean striking(LocalPlayer p){
        return owner==p&&held&&(p.tickCount-attackTick)*.05f<GrandSlamRetail.duration(GrandSlamRetail.HIT,attack);
    }
    private static boolean demoPlaying(LocalPlayer p,float partial){
        return p!=null&&owner==p&&demoGroup>=0
                &&(p.tickCount-demoStart+partial)*.05f<GrandSlamRetail.duration(demoGroup,demoStyle);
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
        partial=HeirloomClock.partial(p,partial);
        if(owner!=p||!held&&!stowing)tick(mc);
        float clock=(p.tickCount+partial)*.05f;
        int group=GrandSlamRetail.MOVE,style=locomotion(p),start=0;
        boolean demo=demoPlaying(p,partial);
        if(demo){
            group=demoGroup;style=demoStyle;start=demoStart;
        }else if(stowing){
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
        float t=group==GrandSlamRetail.MOVE&&!demo?clock-entered:(p.tickCount-start+partial)*.05f;
        if(stowing&&!demo)t=height*GrandSlamRetail.duration(group,style);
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
                group==GrandSlamRetail.DRAW&&style==0?window(.51f,.75f,1.18f,1.55f,t):0);
        if(variant>=0)GrandSlamProps.inspection(stack,collector,light,variant,t,rig);
        if(group==GrandSlamRetail.HIT)GrandSlamProps.sweep(stack,collector,style,t);
        stack.popPose();
    }
    private static int demoGroup(Action action){
        return switch(action){case FIRST_DRAW,DRAW->GrandSlamRetail.DRAW;case INSPECT->GrandSlamRetail.INSPECT;
            case ATTACK,KICK->GrandSlamRetail.HIT;case SHEATHE->GrandSlamRetail.MOVE;
            default->throw new IllegalArgumentException("Unsupported bat action: "+action);};
    }
    private static int demoStyle(Action action,int style){return switch(action){
        case FIRST_DRAW->0;case KICK->11;case SHEATHE->GrandSlamRetail.HOLSTER;default->style;};}
    public static float demoDuration(Action action,int style){return GrandSlamRetail.duration(demoGroup(action),demoStyle(action,style));}
    public static void demo(LocalPlayer p,Action action,int style){
        if(p==null||!p.getMainHandItem().is(Duet.GRAND_SLAM))return;
        if(owner!=p)tick(Minecraft.getInstance());
        owner=p;held=true;first=false;queuedDrawAttack=-1;
        if(DuetClient.isGrandSlamInspecting())DuetClient.stopInspect();
        demoGroup=demoGroup(action);demoStyle=demoStyle(action,style);demoStart=p.tickCount;
        attackTick=drawTick=-10000;
        if(demoGroup==GrandSlamRetail.DRAW)HeirloomAudio.batDraw(demoStyle);
        else if(demoGroup==GrandSlamRetail.HIT)HeirloomAudio.batStrike(demoStyle);
        else if(demoGroup==GrandSlamRetail.INSPECT)HeirloomAudio.play(p,Motion.Clip.GRAND_SLAM_INSPECT,demoStyle);
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(owner!=p||!held)return HeirloomPoseClient.carry(p,partial);
        int group=GrandSlamRetail.MOVE,style=locomotion(p),began=0;
        if(demoPlaying(p,partial)){group=demoGroup;style=demoStyle;began=demoStart;}
        else if(DuetClient.isGrandSlamInspecting()){group=GrandSlamRetail.INSPECT;style=DuetClient.variant;began=DuetClient.start;}
        else if((p.tickCount-attackTick+partial)*.05f<GrandSlamRetail.duration(GrandSlamRetail.HIT,attack)){
            group=GrandSlamRetail.HIT;style=attack;began=attackTick;
        }else if(attackTick<drawTick&&(p.tickCount-drawTick+partial)*.05f<GrandSlamRetail.duration(GrandSlamRetail.DRAW,draw)){
            group=GrandSlamRetail.DRAW;style=draw;began=drawTick;
        }
        return new HeirloomPoseClient.Track(dev.apexduet.hero.HeroActionCatalog.Weapon.GRAND_SLAM,
                Integer.toString(group),style,began,(p.tickCount-began+partial)*.05f);
    }
    private GrandSlamHands(){}
}
