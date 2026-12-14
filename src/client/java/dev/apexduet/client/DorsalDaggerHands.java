package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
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
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static dev.apexduet.client.DorsalDaggerMotion.*;
import static dev.apexduet.client.Motion.Pose;

/** Local first-person animation; damage and block interaction remain vanilla/server-authoritative. */
public final class DorsalDaggerHands {
    private static final HeirloomDrawBag DRAWS=new HeirloomDrawBag(1,8);
    private static LocalPlayer owner;
    private static Clip clip=Clip.IDLE;
    private static int variant,start,lastAttack=-100,previousInspect=-1,queuedAttack=-1,queuedInspect=-1;
    private static SoundInstance sound;
    private static String pendingSound;
    private static boolean spinQueued,spinHeld,spinLoopSound;
    private static float actionOffset;
    private static final float SPIN_EXIT=.20f;
    private static float spinEndingAt=-1;
    private static int demoUntil;
    private static Sample entry,entryTarget,spinStop;
    private static Matrix4f[] spinStopSkin;
    private static Matrix4f[] recoverySkin;
    private static float move,oldMove,crouch,oldCrouch,sprint,oldSprint,stride,oldStride;
    private static java.lang.ref.WeakReference<LocalPlayer> drawn=new java.lang.ref.WeakReference<>(null);

    static boolean equipped(LocalPlayer p){
        return p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().is(Duet.DORSAL_DAGGER);
    }
    public static boolean ownsView(LocalPlayer p){
        return equipped(p)||(p!=null&&owner==p&&p.isAlive()&&!p.isSpectator()
                &&clip==Clip.SHEATHE&&p.getMainHandItem().isEmpty()&&age(p,0)<duration(clip,variant));
    }
    static float age(LocalPlayer p,float partial){return Math.max(0,(p.tickCount-start+partial)*.05f+actionOffset);}
    private static boolean demoPlaying(LocalPlayer p){return p!=null&&owner==p&&p.tickCount<demoUntil;}
    private static boolean blocked(Minecraft mc,LocalPlayer p){
        return mc.gui.screen()!=null||mc.gui.overlay()!=null||p.isUsingItem()||p.isSleeping()||HeroClient.busy();
    }
    private static void stopSound(){
        if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound);
        sound=null;pendingSound=null;
    }
    private static void forget(){
        stopSound();owner=null;clip=Clip.IDLE;entry=entryTarget=spinStop=null;spinStopSkin=recoverySkin=null;lastAttack=-100;spinQueued=spinHeld=spinLoopSound=false;actionOffset=0;spinEndingAt=-1;queuedAttack=queuedInspect=-1;demoUntil=0;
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
    private static Sample entering(Sample from,Sample zero,Sample target,float weight,boolean rigidHands){
        return new Sample(joined(from.hand(),zero.hand(),target.hand(),weight,rigidHands),
                joined(from.knife(),zero.knife(),target.knife(),weight,true),
                joined(from.support(),zero.support(),target.support(),weight,rigidHands),
                Math.clamp(target.unfold()+(from.unfold()-zero.unfold())*weight,0,1),
                Math.clamp(target.energy()+(from.energy()-zero.energy())*weight,0,1),target.beam());
    }
    private static float spinExit(float time){
        return spinEndingAt<0?0:Motion.smooth((time-spinEndingAt)/SPIN_EXIT);
    }
    private static void endSpin(LocalPlayer p){
        if(owner==p&&clip==Clip.SPIN&&spinEndingAt<0){
            float at=age(p,0);
            spinStop=displayed(p,at,0);
            spinStopSkin=DorsalDaggerSpin.skin(variant,at);
            spinEndingAt=at;
            stopSound();
        }
    }
    private static Sample mix(Sample a,Sample b,float u){
        return new Sample(Pose.mixShortest(a.hand(),b.hand(),u),Pose.mixShortest(a.knife(),b.knife(),u),
                Pose.mixShortest(a.support(),b.support(),u),lerp(a.unfold(),b.unfold(),u),
                lerp(a.energy(),b.energy(),u),lerp(a.beam(),b.beam(),u));
    }
    static Sample displayed(LocalPlayer p,float time,float partial){
        float c=lerp(oldCrouch,crouch,partial),s=lerp(oldSprint,sprint,partial);
        // Release stops further native turns at the current pose. Only the short
        // state change back to the moving native carry remains; no extra revolution.
        if(clip==Clip.SPIN&&spinEndingAt>=0)
            return mix(spinStop,sample(Clip.IDLE,0,(p.tickCount+partial)*.05f,0,c,s),spinExit(time));
        float sampleTime=clip==Clip.IDLE?(p.tickCount+partial)*.05f:time;
        Sample target=clip==Clip.SPIN?DorsalDaggerSpin.sample(variant,time):sample(clip,variant,sampleTime,0,c,s);
        // Decay only the old pose residual. The new clip keeps its complete recorded motion.
        float weight=1-Motion.smooth(time/(clip==Clip.ATTACK?.08f:.13f));
        // Keep hand angles on one authored branch; only the blade needs rigid
        // quaternion interpolation. Canonical Euler extraction can flip the
        // wrist roll by 360 degrees in the middle of a weighted arm transition.
        if(entry!=null)target=entering(entry,entryTarget,target,weight,false);
        return target;
    }
    private static void play(LocalPlayer p,Clip next,int style,int tick,String suffix){
        // Input changes state now, even when its sound/action starts next tick.
        // Capturing partial=1 here skipped 50ms of the old arm motion on entry.
        float partial=0;
        Sample prior=owner==p?displayed(p,age(p,partial),partial):null;
        playFrom(p,next,style,tick,suffix,prior);
    }
    private static void playFrom(LocalPlayer p,Clip next,int style,int tick,String suffix,Sample prior){
        Matrix4f[] previousSkin=null;
        if(owner==p&&next!=Clip.DRAW&&(clip==Clip.DRAW||clip==Clip.INSPECT&&variant==1||recoverySkin!=null)){
            float time=age(p,0);
            previousSkin=skinAt(p,time,0);
        }
        // Natural return to idle must not chop the original weapon recording's decay.
        // A new action, item switch or blocked view still cancels the current voice.
        if(next!=Clip.IDLE)stopSound();
        if(owner!=p)bindMovement(p);
        owner=p;clip=next;variant=style;start=tick;actionOffset=0;spinEndingAt=-1;spinStop=null;spinStopSkin=null;spinLoopSound=false;spinQueued=false;queuedAttack=queuedInspect=-1;demoUntil=0;
        if(next==Clip.ATTACK)HeirloomCombatClient.begin(p,dev.apexduet.hero.HeroActionCatalog.Weapon.DORSAL_DAGGER,dev.apexduet.hero.HeroActionCatalog.Action.ATTACK,style,tick,0);
        else HeirloomCombatClient.cancel(p,dev.apexduet.hero.HeroActionCatalog.Weapon.DORSAL_DAGGER);
        recoverySkin=previousSkin;
        entry=next==Clip.DRAW?null:prior;
        entryTarget=entry==null?null:next==Clip.SPIN?DorsalDaggerSpin.sample(style,0):sample(next,style,next==Clip.IDLE?tick*.05f:0,0,crouch,sprint);
        pendingSound=next==Clip.SPIN?"spin_enter":suffix;
        playDueSound(p);
    }
    static Matrix4f[] skinAt(LocalPlayer p,float time,float partial){
        float low=lerp(oldCrouch,crouch,partial),run=lerp(oldSprint,sprint,partial);
        float idleTime=(p.tickCount+partial)*.05f;
        float nativeTime=clip==Clip.IDLE?idleTime:time;
        Matrix4f[] joints;
        if(clip==Clip.SPIN&&spinEndingAt>=0){
            joints=DorsalDaggerMotion.skin(Clip.IDLE,0,idleTime,low,run);
            for(int i=0;i<joints.length;i++)joints[i]=new Matrix4f(spinStopSkin[i]).lerp(joints[i],spinExit(time));
        }else{
            joints=clip==Clip.SPIN?DorsalDaggerSpin.skin(variant,time):
                    DorsalDaggerMotion.skin(clip,variant,nativeTime,low,run);
        }
        if(recoverySkin!=null&&time<.13f){
            float blend=Motion.smooth(time/.13f);
            for(int i=0;i<joints.length;i++)joints[i]=new Matrix4f(recoverySkin[i]).lerp(joints[i],blend);
        }
        return joints;
    }
    private static void playDueSound(LocalPlayer p){
        if(pendingSound!=null&&p.tickCount>=start){
            sound=new SimpleSoundInstance(Duet.id("dorsal_dagger."+pendingSound),SoundSource.PLAYERS,.84f,1f,
                    SoundInstance.createUnseededRandom(),clip==Clip.SPIN&&pendingSound.equals("spin"),0,SoundInstance.Attenuation.NONE,0,0,0,true);
            Minecraft.getInstance().getSoundManager().play(sound);
            pendingSound=null;
        }
    }
    private static void drawIn(LocalPlayer p){
        boolean first=drawn.get()!=p;
        if(first)DRAWS.reset();
        int style=first?0:DRAWS.next(p.getRandom()::nextInt);
        drawn=new java.lang.ref.WeakReference<>(p);
        lastAttack=-100;
        play(p,Clip.DRAW,style,p.tickCount,"draw_"+style);
    }
    static void inspect(LocalPlayer p){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p)||demoPlaying(p))return;
        if(owner!=p||clip==Clip.SHEATHE)drawIn(p);
        if(owner==p&&queuedInspect>=0)return;
        int style=previousInspect<0?p.getRandom().nextInt(3):(previousInspect+1+p.getRandom().nextInt(2))%3;
        previousInspect=style;
        if(presenting(p)){queuedInspect=style;spinQueued=false;endSpin(p);return;}
        play(p,Clip.INSPECT,style,p.tickCount+1,"inspect_"+style);
    }
    private static boolean presenting(LocalPlayer p){
        return owner==p&&(clip==Clip.SPIN||(clip==Clip.DRAW||clip==Clip.INSPECT)&&age(p,0)<duration(clip,variant));
    }
    static void spin(LocalPlayer p){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p)||demoPlaying(p))return;
        if(owner!=p||clip==Clip.SHEATHE)drawIn(p);
        if(owner==p&&clip==Clip.SPIN&&spinEndingAt<0)return;
        if(presenting(p)&&clip!=Clip.SPIN){spinQueued=true;queuedInspect=-1;return;}
        play(p,Clip.SPIN,p.isSprinting()||p.isCrouching()?1:0,p.tickCount+1,"spin");
    }
    static void spinInput(LocalPlayer p,boolean held,boolean clicked){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p)){spinHeld=false;spinQueued=false;return;}
        if(demoPlaying(p)){spinHeld=spinQueued=false;return;}
        boolean pressed=held&&!spinHeld;
        boolean released=!held&&spinHeld;
        spinHeld=held;
        // One continuous phase while held; releases begin the short stop immediately.
        if(pressed||clicked&&!held)spin(p);
        if(released){spinQueued=false;endSpin(p);}
    }
    public static void light(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)||blocked(mc,p)||demoPlaying(p)||p.tickCount-lastAttack<4)return;
        if(owner!=p||clip==Clip.SHEATHE)drawIn(p);
        int style=mc.hitResult instanceof BlockHitResult hit
                &&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock?4:
                !p.onGround()?3:p.isCrouching()?5:p.isSprinting()?6+p.getRandom().nextInt(3):p.getRandom().nextInt(3);
        lastAttack=p.tickCount;
        // Buffer one follow-up; rapid clicks must not erase the visible strike and its sound.
        if(owner==p&&(clip==Clip.ATTACK||clip==Clip.DRAW)&&age(p,0)<duration(clip,variant)){queuedAttack=style;return;}
        play(p,Clip.ATTACK,style,p.tickCount+1,"swing"+style);
    }
    static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(p==null){forget();return;}
        if(mc.isPaused())return;
        if(HeroClient.busy()||p.isUsingItem()||p.isSleeping())return;
        if(!equipped(p)){
            if(owner==p&&p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().isEmpty()){
                if(clip!=Clip.SHEATHE)play(p,Clip.SHEATHE,0,p.tickCount,"sheathe");
                if(age(p,0)>=duration(clip,0))forget();
            }else if(owner!=null)forget();
            return;
        }
        if(owner!=p||clip==Clip.SHEATHE&&!demoPlaying(p))drawIn(p);
        if(recoverySkin!=null&&age(p,0)>=.13f)recoverySkin=null;
        playDueSound(p);
        oldMove=move;oldCrouch=crouch;oldSprint=sprint;
        move=lerp(move,Math.clamp((float)Math.hypot(p.getX()-p.xo,p.getZ()-p.zo)/.18f,0,1),.45f);
        crouch=lerp(crouch,p.isCrouching()?1:0,.35f);
        sprint=lerp(sprint,p.isSprinting()?1:0,.32f);
        // Integrate frequency: multiplying world age by a changing speed jumps stride phase.
        oldStride=stride;
        stride+=(float)(Math.PI*.1)*(1.65f+.65f*sprint*(1-crouch));
        if(stride>Math.PI*2){stride-=(float)(Math.PI*2);oldStride-=(float)(Math.PI*2);}
        if(clip==Clip.SPIN){
            float spinAge=age(p,0);
            if(spinEndingAt<0&&!spinHeld&&spinAge>=DorsalDaggerSpin.entryDuration(variant)+DorsalDaggerSpin.period(variant))endSpin(p);
            if(spinEndingAt<0&&!spinLoopSound&&spinAge>=DorsalDaggerSpin.entryDuration(variant)){
                stopSound();pendingSound="spin";playDueSound(p);spinLoopSound=true;
            }
            if(spinEndingAt<0||age(p,0)-spinEndingAt<SPIN_EXIT)return;
            if(queuedInspect>=0){int next=queuedInspect;play(p,Clip.INSPECT,next,p.tickCount,"inspect_"+next);}
            else play(p,Clip.IDLE,0,p.tickCount,null);
            return;
        }
        if(clip!=Clip.IDLE&&age(p,0)>=duration(clip,variant)){
            if((clip==Clip.ATTACK||clip==Clip.DRAW)&&queuedAttack>=0){
                int next=queuedAttack;
                play(p,Clip.ATTACK,next,p.tickCount,"swing"+next);
            }else if(queuedInspect>=0){
                int next=queuedInspect;
                play(p,Clip.INSPECT,next,p.tickCount,"inspect_"+next);
            }else if(spinQueued||spinHeld){
                Sample prior=displayed(p,age(p,0),0);
                playFrom(p,Clip.SPIN,p.isSprinting()||p.isCrouching()?1:0,p.tickCount,"spin",prior);
            }
            else play(p,Clip.IDLE,0,p.tickCount,null);
        }
    }
    public static boolean draw(PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,float partial,boolean supportFree){
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||HeroClient.busy()||player.isUsingItem()||player.isSleeping())return false;
        partial=HeirloomClock.partial(player,partial);
        if(owner!=player||clip==Clip.SHEATHE&&equipped(player)&&!demoPlaying(player)){if(!equipped(player))return false;drawIn(player);}
        if(!ownsView(player))return false;
        float time=age(player,partial);
        int renderVariant=variant;
        float renderTime=clip==Clip.SPIN&&spinEndingAt>=0?spinEndingAt:time;
        Sample pose=DorsalDaggerView.adapt(displayed(player,time,partial),
                lerp(oldCrouch,crouch,partial),lerp(oldSprint,sprint,partial));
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
            FirstPerson.arm(state,p,c,light,DorsalDaggerView.arm(pose.hand(),true,mirror),!mirror,DorsalDaggerView.ARM_WIDTH,DorsalDaggerView.ARM_LENGTH);
            if(supportFree)FirstPerson.arm(state,p,c,light,DorsalDaggerView.arm(pose.support(),false,mirror),mirror,DorsalDaggerView.ARM_WIDTH,DorsalDaggerView.ARM_LENGTH);
        }
        p.pushPose();
        if(mirror)p.scale(-1,1,1);
        float clock=clip==Clip.IDLE?(player.tickCount+partial)*.05f:
                clip==Clip.SPIN?DorsalDaggerSpin.clock(renderVariant,renderTime):renderTime;
        DorsalDaggerEffectState effects=DorsalDaggerEffectState.forAction(clip,renderVariant,clock);
        if(clip==Clip.SPIN){
            var idle=DorsalDaggerEffectState.forAction(Clip.IDLE,0,clock);
            float wake=renderTime<DorsalDaggerSpin.entryDuration(renderVariant)?0:effects.edgeWake();
            effects=new DorsalDaggerEffectState(wake*(1-spinExit(time)),0,0,0,0,0,
                    idle.baseEnergy(),idle.midEnergy(),idle.tipEnergy());
        }
        Pose blade=pose.knife();
        DorsalDaggerFx.submitRelease(p,c,effects,clock,blade);
        p.translate(blade.x(),blade.y(),blade.z());p.rotate(blade.rotation());
        float scale=DorsalDaggerItemModel.FIRST_PERSON_SCALE;
        p.scale(scale,scale,scale);
        var joints=skinAt(player,time,partial);
        DorsalDaggerSkin.submit(p,c,pose.energy(),effects,joints);
        DorsalDaggerFx.submit(p,c,effects,clip,renderVariant,clock,joints);
        p.popPose();
        return true;
    }
    private static Clip demoClip(Action action){
        return switch(action){
            case FIRST_DRAW,DRAW->Clip.DRAW;case INSPECT->Clip.INSPECT;case SPIN->Clip.SPIN;
            case ATTACK,KICK->Clip.ATTACK;case SHEATHE->Clip.SHEATHE;
            default->throw new IllegalArgumentException("Unsupported dorsal action: "+action);
        };
    }
    private static int demoVariant(Action action,int style){return action==Action.KICK?4:action==Action.FIRST_DRAW?0:style;}
    public static float demoDuration(Action action,int style){
        if(action==Action.SPIN)return DorsalDaggerSpin.entryDuration(style)+DorsalDaggerSpin.period(style)+SPIN_EXIT;
        return duration(demoClip(action),demoVariant(action,style));
    }
    public static void demo(LocalPlayer p,Action action,int style){
        if(!equipped(p))return;
        Clip next=demoClip(action);int v=demoVariant(action,style);
        spinHeld=spinQueued=false;queuedAttack=queuedInspect=-1;
        drawn=new java.lang.ref.WeakReference<>(p);lastAttack=p.tickCount;
        String suffix=switch(next){case DRAW->"draw_"+v;case INSPECT->"inspect_"+v;
            case ATTACK->"swing"+v;case SHEATHE->"sheathe";case SPIN->"spin";case IDLE->null;};
        play(p,next,v,p.tickCount,suffix);
        demoUntil=p.tickCount+(int)Math.ceil(demoDuration(action,style)*20)+1;
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(owner!=p)return HeirloomPoseClient.carry(p,partial);
        float time=clip==Clip.IDLE?(p.tickCount+partial)*.05f:age(p,partial);
        return new HeirloomPoseClient.Track(dev.apexduet.hero.HeroActionCatalog.Weapon.DORSAL_DAGGER,clip.name(),
                clip==Clip.IDLE||clip==Clip.SHEATHE?0:variant,start,time);
    }
    private DorsalDaggerHands(){}
}
