package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.client.Motion.Pose;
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
import static dev.apexduet.client.SerpentStingMotion.*;

/** First-person weapon and vanilla-skin arm animation for Serpent's Sting. */
public final class SerpentStingHands {
    private static final HeirloomDrawBag DRAWS=new HeirloomDrawBag(1,8);
    private static LocalPlayer owner,drawnOwner,countOwner;
    private static Clip clip=Clip.IDLE;
    private static int variant,startTick,lastAttack=-100,previousInspect=-1,queuedAttack=-1;
    private static Sample entry;
    private static Sample actionStart;
    private static org.joml.Matrix4f[] entrySkin,actionSkinStart;
    private static float startOffset,spinStopAt=-1,killCount;
    private static int spinSoundStep=-1;
    private static float previousLow,low,previousRun,run;
    private static boolean spinHeld,tapSpin;
    private static int demoUntil;
    private static SoundInstance sound;
    private static String pendingSound;
    static final float ARM_WIDTH=.50f,ARM_LENGTH=.62f;

    public static boolean equipped(LocalPlayer p) {
        return p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().is(Duet.SERPENT_STING);
    }

    public static boolean ownsView(LocalPlayer p) {
        return equipped(p)||(p!=null&&owner==p&&clip==Clip.SHEATHE
                &&p.getMainHandItem().isEmpty()&&age(p,0)<duration(Clip.SHEATHE,0));
    }

    private static boolean blocked(Minecraft mc,LocalPlayer p) {
        return p==null||mc.gui.screen()!=null||mc.gui.overlay()!=null||p.isUsingItem()
                ||p.isSleeping()||HeroClient.busy();
    }

    private static void stopSound() {
        if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound);
        sound=null;pendingSound=null;
    }

    private static void playDueSound(LocalPlayer p) {
        if(pendingSound==null||p.tickCount<startTick)return;
        sound=new SimpleSoundInstance(Duet.id("serpent."+pendingSound),SoundSource.PLAYERS,.78f,1f,
                SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        Minecraft.getInstance().getSoundManager().play(sound);
        pendingSound=null;
    }

    private static void playSpinSound(LocalPlayer p,float time) {
        if(clip!=Clip.SPIN||spinStopAt>=0&&time>=spinStopAt)return;
        float cycle=duration(Clip.SPIN,variant),local=time%cycle;
        int first=Math.floorMod(variant,2)==0?1:0;
        int step=(int)(time/cycle)*2+(local<SerpentStingNative.spinLegDuration(first)?0:1);
        if(step==spinSoundStep)return;
        spinSoundStep=step;
        stopSound();
        pendingSound="regrip_"+SerpentStingNative.spinLegAt(variant,time);
        playDueSound(p);
    }

    private static float age(LocalPlayer p,float partial) {
        return Math.max(0,(p.tickCount-startTick+partial)*.05f+startOffset);
    }
    private static boolean demoPlaying(LocalPlayer p){return p!=null&&owner==p&&p.tickCount<demoUntil;}

    private static float smooth(float x) {
        x=Math.clamp(x,0,1);
        return x*x*(3-2*x);
    }

    private static Sample mix(Sample a,Sample b,float u) {
        float t=smooth(u);
        return new Sample(Pose.mixShortest(a.hand(),b.hand(),t),Pose.mixShortest(a.knife(),b.knife(),t),
                Pose.mixShortest(a.support(),b.support(),t),a.energy()+(b.energy()-a.energy())*t);
    }

    private static Pose enter(Pose target,Pose start,Pose from,float remaining) {
        var residual=from.rotation().mul(start.rotation().invert());
        residual.slerp(new org.joml.Quaternionf(),1-remaining).mul(target.rotation());
        var e=residual.getEulerAnglesZYX(new org.joml.Vector3f()).mul(180f/(float)Math.PI);
        return new Pose(target.x()+(from.x()-start.x())*remaining,
                target.y()+(from.y()-start.y())*remaining,target.z()+(from.z()-start.z())*remaining,
                e.z,e.y,e.x);
    }

    /** Fade only the entry difference; do not slow the source animation a second time. */
    private static Sample enter(Sample target,float time,float seconds) {
        if(entry==null||actionStart==null||time>=seconds)return target;
        float remaining=1-smooth(time/seconds);
        return new Sample(enter(target.hand(),actionStart.hand(),entry.hand(),remaining),
                enter(target.knife(),actionStart.knife(),entry.knife(),remaining),
                enter(target.support(),actionStart.support(),entry.support(),remaining),
                target.energy()+(entry.energy()-actionStart.energy())*remaining);
    }

    private static Sample idle(LocalPlayer p,float partial) {
        double speed=Math.hypot(p.getX()-p.xo,p.getZ()-p.zo);
        float movement=(float)Math.clamp(speed/.22,0,1);
        return SerpentStingMotion.sample(Clip.IDLE,0,(p.tickCount+partial)*.05f,movement,
                previousLow+(low-previousLow)*partial,previousRun+(run-previousRun)*partial);
    }

    static Sample current(LocalPlayer p,float partial) {
        float t=age(p,partial);
        if(clip==Clip.SPIN) {
            if(spinStopAt>=0&&t>=spinStopAt) {
                int leg=SerpentStingNative.spinLegAt(variant,Math.max(0,spinStopAt-.001f));
                Sample end=SerpentStingNative.spinLeg(leg,SerpentStingNative.spinLegDuration(leg));
                Sample base=idle(p,partial);
                return mix(end,base,(t-spinStopAt)/.15f);
            }
            Sample target=continuousSpin(variant,t);
            return enter(target,t,.16f);
        }
        if(clip==Clip.IDLE)return idle(p,partial);
        float d=duration(clip,variant);
        Sample target=SerpentStingMotion.sample(clip,variant,t,0,p.isCrouching()?1:0,p.isSprinting()?1:0);
        target=enter(target,t,.15f);
        if(t>d)target=mix(target,idle(p,partial),(t-d)/.15f);
        return target;
    }

    /** The source legs share knife/right-palm endpoints, but their support poses differ. */
    static Sample continuousSpin(int style,float time) {
        Sample target=SerpentStingMotion.sample(Clip.SPIN,style,time,0,0,0);
        float cycle=duration(Clip.SPIN,style),local=time%cycle;
        int first=Math.floorMod(style,2)==0?1:0,leg=SerpentStingNative.spinLegAt(style,time);
        float start=time-local+(leg==first?0:SerpentStingNative.spinLegDuration(first));
        float elapsed=time-start;
        if(start<=0||elapsed>=.10f)return target;
        Sample from=SerpentStingNative.spinLeg(1-leg,SerpentStingNative.spinLegDuration(1-leg));
        Sample zero=SerpentStingNative.spinLeg(leg,0);
        return new Sample(target.hand(),target.knife(),
                enter(target.support(),zero.support(),from.support(),1-smooth(elapsed/.10f)),target.energy());
    }

    private static void play(LocalPlayer p,Clip next,int style,int tick,float offset) {
        Sample from=owner==p?current(p,0):null;
        var fromSkin=owner==p?currentSkin(p,0,previousLow,previousRun):null;
        stopSound();
        owner=p;clip=next;variant=style;startTick=tick;startOffset=offset;demoUntil=0;
        if(next==Clip.ATTACK)HeirloomCombatClient.begin(p,dev.apexduet.hero.HeroActionCatalog.Weapon.SERPENT_STING,dev.apexduet.hero.HeroActionCatalog.Action.ATTACK,style,tick,offset);
        else HeirloomCombatClient.cancel(p,dev.apexduet.hero.HeroActionCatalog.Weapon.SERPENT_STING);
        actionStart=SerpentStingMotion.sample(next,style,0,0,p.isCrouching()?1:0,p.isSprinting()?1:0);
        actionSkinStart=skin(next,style,0,p.isCrouching()?1:0,p.isSprinting()?1:0);
        entrySkin=fromSkin;
        entry=from;spinStopAt=-1;spinSoundStep=-1;tapSpin=false;
        if(next!=Clip.ATTACK)queuedAttack=-1;
        pendingSound=switch(next) {
            case DRAW->"draw_"+style;case INSPECT->"inspect_"+style;case ATTACK->"swing"+style;
            case SHEATHE->"sheathe";case SPIN,IDLE->null;
        };
        playDueSound(p);
        if(next==Clip.SPIN)playSpinSound(p,0);
    }

    private static void bind(LocalPlayer p) {
        if(owner==p&&clip!=Clip.SHEATHE)return;
        if(owner!=p){previousLow=low=p.isCrouching()?1:0;previousRun=run=p.isSprinting()?1:0;}
        boolean first=drawnOwner!=p;
        if(first)DRAWS.reset();
        int style=first?0:DRAWS.next(p.getRandom()::nextInt);
        drawnOwner=p;lastAttack=-100;
        if(countOwner!=p){countOwner=p;killCount=0;}
        play(p,Clip.DRAW,style,p.tickCount,0);
    }

    public static void inspect(LocalPlayer p) {
        if(!equipped(p)||blocked(Minecraft.getInstance(),p)||demoPlaying(p))return;
        bind(p);
        if(drawing(p))return;
        int count=SerpentStingMotion.inspectCount();
        int next=previousInspect<0?p.getRandom().nextInt(count):
                count<=1?0:(previousInspect+1+p.getRandom().nextInt(count-1))%count;
        previousInspect=next;
        play(p,Clip.INSPECT,next,p.tickCount+1,0);
    }

    private static void startSpin(LocalPlayer p,boolean tap) {
        bind(p);
        if(drawing(p))return;
        Sample from=current(p,0);
        play(p,Clip.SPIN,p.isSprinting()||p.isCrouching()?1:0,p.tickCount,0);
        entry=from;tapSpin=tap;
        if(tap)spinStopAt=duration(Clip.SPIN,variant);
    }

    private static void stopSpin(LocalPlayer p) {
        if(owner!=p||clip!=Clip.SPIN||spinStopAt>=0)return;
        spinStopAt=spinEnd(variant,age(p,0),p.isCrouching()||p.isSprinting());
    }

    /** Finish the active native leg, then return through the other leg only if required. */
    static float spinEnd(int style,float time,boolean lowCarry) {
        float end=SerpentStingNative.spinBoundary(style,time);
        int leg=SerpentStingNative.spinLegAt(style,time),wanted=lowCarry?1:0;
        return leg==wanted?end:end+SerpentStingNative.spinLegDuration(wanted);
    }

    public static void spinInput(LocalPlayer p,boolean held,boolean clicked) {
        Minecraft mc=Minecraft.getInstance();
        if(!equipped(p)||blocked(mc,p)) {
            if(owner==p&&clip==Clip.SPIN)stopSpin(p);
            spinHeld=false;tapSpin=false;
            return;
        }
        if(demoPlaying(p)){spinHeld=false;return;}
        boolean pressed=held&&!spinHeld;
        boolean released=!held&&spinHeld;
        spinHeld=held;
        if(pressed) {
            if(owner==p&&clip==Clip.SPIN&&spinStopAt>=0&&age(p,0)<spinStopAt)spinStopAt=-1;
            else startSpin(p,false);
        }
        else if(clicked&&!held)startSpin(p,true);
        if(released)stopSpin(p);
    }

    public static void attack(Minecraft mc) {
        LocalPlayer p=mc.player;
        if(!equipped(p)||blocked(mc,p)||demoPlaying(p)||p.tickCount-lastAttack<4)return;
        bind(p);lastAttack=p.tickCount;
        int style;
        if(mc.hitResult instanceof BlockHitResult hit
                &&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock)style=10;
        else if(!p.onGround())style=9;
        else if(p.isCrouching()&&(p.isSprinting()||p.getDeltaMovement().horizontalDistanceSqr()>.0256))style=8;
        else if(p.isCrouching())style=3+p.getRandom().nextInt(3);
        else if(p.isSprinting())style=6+p.getRandom().nextInt(2);
        else style=p.getRandom().nextInt(3);
        if(drawing(p)||clip==Clip.ATTACK&&age(p,0)<duration(clip,variant))queuedAttack=style;
        else play(p,Clip.ATTACK,style,p.tickCount+1,0);
    }

    private static boolean drawing(LocalPlayer p) {
        return owner==p&&clip==Clip.DRAW&&age(p,0)<duration(clip,variant);
    }

    public static void onKill(LocalPlayer p) {
        if(owner==p&&equipped(p))killCount=Math.min(5,killCount+1);
    }

    public static void tick(Minecraft mc) {
        LocalPlayer p=mc.player;
        if(p==null||!p.isAlive()||p.isSpectator()) {clear();return;}
        if(mc.isPaused())return;
        if(HeroClient.busy()||p.isUsingItem())return;
        if(!equipped(p)) {
            spinHeld=false;
            if(owner==p&&p.getMainHandItem().isEmpty()) {
                if(clip!=Clip.SHEATHE)play(p,Clip.SHEATHE,0,p.tickCount,0);
                if(age(p,0)>=duration(Clip.SHEATHE,0))clear();
            } else if(owner!=null)clear();
            return;
        }
        if(owner!=p||clip==Clip.SHEATHE&&!demoPlaying(p))bind(p);
        previousLow=low;previousRun=run;
        low+=((p.isCrouching()?1:0)-low)*.38f;
        run+=((p.isSprinting()?1:0)-run)*.38f;
        playDueSound(p);
        float t=age(p,0);
        playSpinSound(p,t);
        if(clip==Clip.SPIN&&spinStopAt>=0&&t-spinStopAt>=.15f) {
            clip=Clip.IDLE;entry=null;entrySkin=actionSkinStart=null;spinStopAt=-1;tapSpin=false;
        } else if((clip==Clip.ATTACK||clip==Clip.DRAW)&&queuedAttack>=0&&t>=duration(clip,variant)) {
            int next=queuedAttack;queuedAttack=-1;
            play(p,Clip.ATTACK,next,p.tickCount,0);
        } else if(clip!=Clip.IDLE&&clip!=Clip.SPIN&&t>=duration(clip,variant)+.15f) {
            clip=Clip.IDLE;entry=null;entrySkin=actionSkinStart=null;
        }
        if(spinHeld&&clip==Clip.IDLE)startSpin(p,false);
    }

    private static void clear() {
        stopSound();
        owner=null;clip=Clip.IDLE;entry=actionStart=null;spinStopAt=-1;spinSoundStep=-1;
        entrySkin=actionSkinStart=null;
        spinHeld=tapSpin=false;lastAttack=-100;queuedAttack=-1;demoUntil=0;
        previousLow=low=previousRun=run=0;
    }

    public static boolean draw(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,
                               int light,float partial,boolean supportFree) {
        Minecraft mc=Minecraft.getInstance();LocalPlayer p=mc.player;
        if(!ownsView(p)||HeroClient.busy()||p.isUsingItem()||state.avatarRenderState==null)return false;
        partial=HeirloomClock.partial(p,partial);
        if(owner!=p||clip==Clip.SHEATHE&&equipped(p)&&!demoPlaying(p))bind(p);
        Sample pose=current(p,partial);
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        if(!state.avatarRenderState.isInvisible) {
            boolean slim=state.avatarRenderState.skin.model()==net.minecraft.world.entity.player.PlayerModelType.SLIM;
            armAtGrip(state,poses,collector,light,pose.hand(),true,mirror,slim,true);
            if(supportFree)armAtGrip(state,poses,collector,light,pose.support(),false,mirror,slim,false);
        }
        float clock=p.tickCount+partial;
        poses.pushPose();
        if(mirror)poses.scale(-1,1,1);
        float actionTime=age(p,partial);
        float carryLow=previousLow+(low-previousLow)*partial;
        float carryRun=previousRun+(run-previousRun)*partial;
        SerpentStingNativeFx.submit(poses,collector,clip,variant,actionTime,carryLow,carryRun);
        SerpentStingItemModel.submitHeld(poses,collector,light,OverlayTexture.NO_OVERLAY,
                pose.knife(),pose.energy(),killCount,clock*.05f,currentSkin(p,partial,carryLow,carryRun));
        if(clip==Clip.INSPECT) {
            SerpentStingProps.submit(poses,collector,light,OverlayTexture.NO_OVERLAY,
                    variant,actionTime,pose);
            SerpentStingHologram.submit(poses,collector,light,OverlayTexture.NO_OVERLAY,
                    variant,actionTime,pose);
        }
        poses.popPose();
        if(clip==Clip.ATTACK&&variant==10&&!state.avatarRenderState.isInvisible)
            FirstPerson.kickNormalized(state,poses,collector,light,age(p,partial)/duration(clip,variant),mirror);
        return true;
    }

    static org.joml.Matrix4f[] currentSkin(LocalPlayer p,float partial,float crouch,float sprint) {
        float time=age(p,partial),clock=(p.tickCount+partial)*.05f;
        if(clip==Clip.IDLE)return skin(Clip.IDLE,0,clock,crouch,sprint);
        org.joml.Matrix4f[] joints;
        float release;
        if(clip==Clip.SPIN&&spinStopAt>=0&&time>=spinStopAt) {
            int leg=SerpentStingNative.spinLegAt(variant,Math.max(0,spinStopAt-.001f));
            joints=SerpentStingNative.spinLegSkin(leg,SerpentStingNative.spinLegDuration(leg));
            release=smooth((time-spinStopAt)/.15f);
        } else {
            joints=skin(clip,variant,time,crouch,sprint);
            float seconds=clip==Clip.SPIN?.16f:.15f;
            if(entrySkin!=null&&actionSkinStart!=null&&time<seconds)
                joints=SerpentStingNative.enterSkin(joints,actionSkinStart,entrySkin,1-smooth(time/seconds));
            release=clip==Clip.SPIN?0:smooth((time-duration(clip,variant))/.15f);
        }
        if(release>0) {
            var rest=skin(Clip.IDLE,0,clock,crouch,sprint);
            joints=SerpentStingNative.blendSkin(joints,rest,release);
        }
        return joints;
    }

    /** Align the vanilla skin's palm contact point to the authored grip point. */
    private static void armAtGrip(PlayerRenderState state,PoseStack poses,SubmitNodeCollector collector,
                                  int light,Pose grip,boolean right,boolean mirror,boolean slim,boolean held) {
        FirstPerson.arm(state,poses,collector,light,armFrame(grip,right,mirror,slim,held),
                right!=mirror,ARM_WIDTH,ARM_LENGTH);
    }

    static ArmFrame armFrame(Pose grip,boolean right,boolean mirror,boolean slim,boolean held) {
        var shoulder=new org.joml.Vector3f(right?.64f:-.58f,right?-.88f:-.90f,-.28f);
        var y=new org.joml.Vector3f(grip.x(),grip.y(),grip.z()).sub(shoulder).normalize();
        var x=new org.joml.Vector3f(-1,0,0).fma(y.x,y);
        if(x.lengthSquared()<1e-5f)x.set(0,0,1).fma(-y.z,y);
        x.normalize().rotateAxis((right?.24f:-.24f)+grip.roll()*(float)Math.PI/180,y.x,y.y,y.z);
        var z=new org.joml.Vector3f(x).cross(y);
        float reflection=mirror?-1:1;
        ArmFrame frame=new ArmFrame(reflection*grip.x(),grip.y(),grip.z(),
                x.x,reflection*x.y,reflection*x.z,reflection*y.x,y.y,y.z,reflection*z.x,z.y,z.z);
        float side=right!=mirror?1:-1;
        float px=held?side*(slim?.7f:1f)*ARM_WIDTH/16f:0;
        float py=(10f-8.8f)*ARM_LENGTH/16f;
        float pz=(held?.6f:-1.5f)*ARM_WIDTH/16f;
        var socket=frame.point(px,py,pz);
        float targetX=mirror?-grip.x():grip.x();
        return new ArmFrame(frame.x()+targetX-socket.x(),frame.y()+grip.y()-socket.y(),
                frame.z()+grip.z()-socket.z(),frame.xx(),frame.xy(),frame.xz(),
                frame.yx(),frame.yy(),frame.yz(),frame.zx(),frame.zy(),frame.zz());
    }

    private static Clip demoClip(Action action){
        return switch(action){
            case FIRST_DRAW,DRAW->Clip.DRAW;case INSPECT->Clip.INSPECT;case SPIN->Clip.SPIN;
            case ATTACK,KICK->Clip.ATTACK;case SHEATHE->Clip.SHEATHE;
            default->throw new IllegalArgumentException("Unsupported serpent action: "+action);
        };
    }
    private static int demoVariant(Action action,int style){return action==Action.KICK?10:action==Action.FIRST_DRAW?0:style;}
    public static float demoDuration(Action action,int style){return duration(demoClip(action),demoVariant(action,style))+.15f;}
    public static void demo(LocalPlayer p,Action action,int style){
        if(!equipped(p))return;
        if(owner!=p){previousLow=low=p.isCrouching()?1:0;previousRun=run=p.isSprinting()?1:0;}
        drawnOwner=p;if(countOwner!=p){countOwner=p;killCount=0;}
        queuedAttack=-1;spinHeld=false;lastAttack=p.tickCount;
        Clip next=demoClip(action);int v=demoVariant(action,style);
        play(p,next,v,p.tickCount,0);
        if(next==Clip.SPIN){tapSpin=true;spinStopAt=duration(Clip.SPIN,v);}
        demoUntil=p.tickCount+(int)Math.ceil(demoDuration(action,style)*20)+1;
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(owner!=p)return HeirloomPoseClient.carry(p,partial);
        float time=clip==Clip.IDLE?(p.tickCount+partial)*.05f:age(p,partial);
        return new HeirloomPoseClient.Track(dev.apexduet.hero.HeroActionCatalog.Weapon.SERPENT_STING,clip.name(),
                clip==Clip.IDLE||clip==Clip.SHEATHE?0:variant,startTick,time);
    }
    private SerpentStingHands() {}
}
