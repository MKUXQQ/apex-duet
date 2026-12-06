package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.DorsalDaggerMotion.*;
import static dev.apexduet.client.Motion.Pose;

/** Local first-person animation; damage and block interaction remain vanilla/server-authoritative. */
public final class DorsalDaggerHands {
    private static LocalPlayer owner;
    private static Clip clip=Clip.IDLE;
    private static int variant,start,lastAttack=-100,previousInspect=-1,queuedAttack=-1,queuedInspect=-1;
    private static SoundInstance sound;
    private static String pendingSound;
    private static boolean spinQueued;
    private static Sample entry,entryTarget;
    private static float move,oldMove,crouch,oldCrouch,sprint,oldSprint,stride,oldStride;
    private static java.lang.ref.WeakReference<LocalPlayer> drawn=new java.lang.ref.WeakReference<>(null);

    static boolean equipped(LocalPlayer p){
        return p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().is(Duet.DORSAL_DAGGER);
    }
    public static boolean ownsView(LocalPlayer p){
        return equipped(p)||(p!=null&&owner==p&&p.isAlive()&&!p.isSpectator()
                &&clip==Clip.SHEATHE&&p.getMainHandItem().isEmpty()&&age(p,0)<duration(clip,variant));
    }
    private static float age(LocalPlayer p,float partial){return Math.max(0,(p.tickCount-start+partial)*.05f);}
    private static boolean blocked(Minecraft mc,LocalPlayer p){
        return mc.gui.screen()!=null||mc.gui.overlay()!=null||p.isUsingItem()||p.isSleeping()||HeroClient.busy();
    }
    private static void stopSound(){
        if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound);
        sound=null;pendingSound=null;
    }
    private static void forget(){
        stopSound();owner=null;clip=Clip.IDLE;entry=entryTarget=null;lastAttack=-100;spinQueued=false;queuedAttack=queuedInspect=-1;
    }
    private static void bindMovement(LocalPlayer p){
        move=oldMove=stride=oldStride=0;crouch=oldCrouch=p.isCrouching()?1:0;sprint=oldSprint=p.isSprinting()?1:0;
    }
    private static float lerp(float a,float b,float f){return a+(b-a)*f;}
    private static float angle(float a){return a-360*(float)Math.floor((a+180)/360);}
    private static Pose joined(Pose from,Pose zero,Pose target,float weight,boolean rigid){
        if(weight<=0)return target;
        float x=target.x()+(from.x()-zero.x())*weight;
        float y=target.y()+(from.y()-zero.y())*weight;
        float z=target.z()+(from.z()-zero.z())*weight;
        if(!rigid)return new Pose(x,y,z,target.angle()+angle(from.angle()-zero.angle())*weight,
                target.pitch()+angle(from.pitch()-zero.pitch())*weight,target.roll()+angle(from.roll()-zero.roll())*weight);
        var residual=from.rotation().mul(zero.rotation().invert());
        var q=new Quaternionf().slerp(residual,weight).mul(target.rotation());
        var e=q.getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
        return new Pose(x,y,z,e.z,e.y,e.x);
    }
    private static Sample displayed(LocalPlayer p,float time,float partial){
        float c=lerp(oldCrouch,crouch,partial),s=lerp(oldSprint,sprint,partial);
        float sampleTime=clip==Clip.IDLE?(p.tickCount+partial)*.05f:time;
        Sample target=sample(clip,variant,sampleTime,0,c,s);
        if(entry==null)return target;
        // Decay only the old pose residual. The new clip keeps its complete recorded motion.
        float weight=1-Motion.smooth(time/(clip==Clip.ATTACK?.08f:.13f));
        return new Sample(joined(entry.hand(),entryTarget.hand(),target.hand(),weight,false),
                joined(entry.knife(),entryTarget.knife(),target.knife(),weight,true),
                joined(entry.support(),entryTarget.support(),target.support(),weight,false),
                Math.clamp(target.unfold()+(entry.unfold()-entryTarget.unfold())*weight,0,1),
                Math.clamp(target.energy()+(entry.energy()-entryTarget.energy())*weight,0,1),target.beam());
    }
    private static void play(LocalPlayer p,Clip next,int style,int tick,String suffix){
        Sample prior=owner==p?displayed(p,age(p,Math.clamp(tick-p.tickCount,0,1)),Math.clamp(tick-p.tickCount,0,1)):null;
        // Natural return to idle must not chop the original weapon recording's decay.
        // A new action, item switch or blocked view still cancels the current voice.
        if(next!=Clip.IDLE)stopSound();
        if(owner!=p)bindMovement(p);
        owner=p;clip=next;variant=style;start=tick;spinQueued=false;queuedAttack=queuedInspect=-1;
        entry=next==Clip.DRAW?null:prior;
        entryTarget=entry==null?null:sample(next,style,next==Clip.IDLE?tick*.05f:0,0,crouch,sprint);
        pendingSound=suffix;
        playDueSound(p);
    }
    private static void playDueSound(LocalPlayer p){
        if(pendingSound!=null&&p.tickCount>=start){
            sound=new SimpleSoundInstance(Duet.id("dorsal_dagger."+pendingSound),SoundSource.PLAYERS,.84f,1f,
                    SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
            Minecraft.getInstance().getSoundManager().play(sound);
            pendingSound=null;
        }
    }
    private static void drawIn(LocalPlayer p){
        // Keep native draw identities: 1/6/7/8 are reverse-grip sprint draws;
        // 2/3/4/5 are standing draws. First acquisition keeps the full drawfirst.
        int style;
        if(drawn.get()!=p)style=0;
        else if(p.isSprinting()||p.isCrouching()){
            int pick=p.getRandom().nextInt(4);
            style=pick==0?1:5+pick;
        }else style=2+p.getRandom().nextInt(4);
        drawn=new java.lang.ref.WeakReference<>(p);
        lastAttack=-100;
        play(p,Clip.DRAW,style,p.tickCount,"draw_"+style);
    }
    static void inspect(LocalPlayer p){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p))return;
        if(owner==p&&queuedInspect>=0)return;
        int style=previousInspect<0?p.getRandom().nextInt(3):(previousInspect+1+p.getRandom().nextInt(2))%3;
        previousInspect=style;
        if(presenting(p)){queuedInspect=style;spinQueued=false;return;}
        play(p,Clip.INSPECT,style,p.tickCount+1,"inspect_"+style);
    }
    private static boolean presenting(LocalPlayer p){
        return owner==p&&(clip==Clip.DRAW||clip==Clip.INSPECT||clip==Clip.SPIN)&&age(p,0)<duration(clip,variant);
    }
    static void spin(LocalPlayer p){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p))return;
        if(presenting(p)){spinQueued=true;queuedInspect=-1;return;}
        play(p,Clip.SPIN,p.isSprinting()||p.isCrouching()?1:0,p.tickCount+1,"spin");
    }
    public static void light(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)||blocked(mc,p)||p.tickCount-lastAttack<4)return;
        int style=mc.hitResult instanceof BlockHitResult hit
                &&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock?4:
                !p.onGround()?3:p.isCrouching()?5:p.isSprinting()?6+p.getRandom().nextInt(3):p.getRandom().nextInt(3);
        lastAttack=p.tickCount;
        // Buffer one follow-up; rapid clicks must not erase the visible strike and its sound.
        if(owner==p&&clip==Clip.ATTACK&&age(p,0)<duration(clip,variant)){queuedAttack=style;return;}
        play(p,Clip.ATTACK,style,p.tickCount+1,"swing"+style);
    }
    static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(p==null){forget();return;}
        if(mc.isPaused())return;
        if(blocked(mc,p)){forget();return;}
        if(!equipped(p)){
            if(owner==p&&p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().isEmpty()){
                if(clip!=Clip.SHEATHE)play(p,Clip.SHEATHE,0,p.tickCount,"sheathe");
                if(age(p,0)>=duration(clip,0))forget();
            }else if(owner!=null)forget();
            return;
        }
        if(owner!=p||clip==Clip.SHEATHE)drawIn(p);
        playDueSound(p);
        oldMove=move;oldCrouch=crouch;oldSprint=sprint;
        move=lerp(move,Math.clamp((float)Math.hypot(p.getX()-p.xo,p.getZ()-p.zo)/.18f,0,1),.45f);
        crouch=lerp(crouch,p.isCrouching()?1:0,.35f);
        sprint=lerp(sprint,p.isSprinting()?1:0,.32f);
        // Integrate frequency: multiplying world age by a changing speed jumps stride phase.
        oldStride=stride;
        stride+=(float)(Math.PI*.1)*(1.65f+.65f*sprint*(1-crouch));
        if(stride>Math.PI*2){stride-=(float)(Math.PI*2);oldStride-=(float)(Math.PI*2);}
        if(clip!=Clip.IDLE&&age(p,0)>=duration(clip,variant)){
            if(clip==Clip.ATTACK&&queuedAttack>=0){
                int next=queuedAttack;
                play(p,Clip.ATTACK,next,p.tickCount,"swing"+next);
            }else if(queuedInspect>=0){
                int next=queuedInspect;
                play(p,Clip.INSPECT,next,p.tickCount,"inspect_"+next);
            }else if(spinQueued)play(p,Clip.SPIN,p.isSprinting()||p.isCrouching()?1:0,p.tickCount,"spin");
            else play(p,Clip.IDLE,0,p.tickCount,null);
        }
    }
    public static boolean draw(PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,float partial,boolean supportFree){
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||blocked(mc,player))return false;
        if(owner!=player||clip==Clip.SHEATHE&&equipped(player)){if(!equipped(player))return false;drawIn(player);}
        if(!ownsView(player))return false;
        float time=age(player,partial);
        Sample pose=displayed(player,time,partial);
        // Native sprint already contains its authored arm cycle; add only the missing walk layer.
        float gait=lerp(oldStride,stride,partial);
        float strength=lerp(oldMove,move,partial)*(1-lerp(oldSprint,sprint,partial));
        float dx=.0055f*strength*(float)Math.sin(gait),dy=.0035f*strength*(float)Math.cos(2*gait);
        float dz=.003f*strength*(float)Math.sin(gait);
        pose=new Sample(pose.hand().shift(dx,dy,dz,0,0,0),pose.knife().shift(dx,dy,dz,0,0,0),
                pose.support().shift(-.003f*strength*(float)Math.sin(gait),0,0,0,0,0),
                pose.unfold(),pose.energy(),pose.beam());
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        if(!state.avatarRenderState.isInvisible){
            FirstPerson.arm(state,p,c,light,DorsalDaggerView.arm(pose.hand(),true,mirror),!mirror,DorsalDaggerView.ARM_WIDTH);
            if(supportFree)FirstPerson.arm(state,p,c,light,DorsalDaggerView.arm(pose.support(),false,mirror),mirror,DorsalDaggerView.ARM_WIDTH);
        }
        p.pushPose();
        if(mirror)p.scale(-1,1,1);
        float clock=clip==Clip.IDLE?(player.tickCount+partial)*.05f:time;
        DorsalDaggerEffectState effects=DorsalDaggerEffectState.forAction(clip,variant,clock);
        DorsalDaggerFx.submitRelease(p,c,effects,clock);
        Pose blade=pose.knife();
        p.translate(blade.x(),blade.y(),blade.z());p.rotate(blade.rotation());
        float scale=DorsalDaggerItemModel.FIRST_PERSON_SCALE;
        p.scale(scale,scale,scale);
        var joints=DorsalDaggerMotion.skin(clip,variant,clock,lerp(oldCrouch,crouch,partial),lerp(oldSprint,sprint,partial));
        DorsalDaggerSkin.submit(p,c,pose.energy(),effects,joints);
        DorsalDaggerFx.submit(p,c,effects,clip,variant,clock,joints);
        p.popPose();
        return true;
    }
    private DorsalDaggerHands(){}
}
