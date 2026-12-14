package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.HeroActionCatalog.Action;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3f;
import static dev.apexduet.client.PrismMotion.*;
import static dev.apexduet.hero.HeroActionCatalog.Weapon.PRISM_KUNAI;

public final class PrismHands {
    private static LocalPlayer owner;
    private static WeakReference<LocalPlayer> inspector=new WeakReference<>(null);
    private static int nextInspect;
    private static final int HOLD_TICKS=3, TURN_TICKS=Math.round(SPIN.duration()*20), CUT_TICKS=7;
    private static int inspectPressed=-1;
    private static int start, slot, lastCut, releaseAt;
    private static boolean stowing;
    private static PrismMotion clip=IDLE;
    private static Sample entry;
    private static boolean spinHeld, inspectSpin, backwards, heavyHeld;
    private static float age(LocalPlayer p,float partial){return Math.max(0,(p.tickCount-start+partial)*.05f);}
    public static boolean equipped(LocalPlayer p){
        return PRISM_KUNAI.available() && p!=null && p.isAlive() && !p.isSpectator()
                && PRISM_KUNAI.matches(p.getMainHandItem());
    }
    public static boolean ownsView(LocalPlayer p){
        return equipped(p) || owner!=null && owner==p && stowing && p.getMainHandItem().isEmpty()
                && p.isAlive() && !p.isSpectator() && age(p,0)<clip.duration();
    }
    private static void clear(){
        if(owner!=null){
            PrismAudio.stop();
            if(clip==HEAVY)HeirloomCombatClient.cancel(owner,PRISM_KUNAI);
        }
        owner=null; entry=null; clip=IDLE; spinHeld=inspectSpin=backwards=stowing=heavyHeld=false;
        inspectPressed=-1;
    }
    private static void bind(LocalPlayer p){
        if(owner==p && !stowing && slot==p.getInventory().getSelectedSlot())return;
        clear();owner=p;slot=p.getInventory().getSelectedSlot();
        lastCut=-100;play(p,DRAW,p.tickCount);
    }
    private static void play(LocalPlayer p,PrismMotion next,int tick){
        entry=next==DRAW || next==IDLE || next==CATCH && clip==SPIN ? null : pose(clip,age(p,tick-p.tickCount),entry);
        clip=next;start=tick;
        PrismAudio.start(p,next,tick);
        if(next==SPIN)releaseAt=start+TURN_TICKS;
        else if(next!=IDLE){inspectPressed=-1;inspectSpin=false;}
        if(next==HEAVY||next==SWEEP||next==RETURN)
            HeirloomCombatClient.begin(p,PRISM_KUNAI,next==HEAVY?Action.HEAVY:Action.ATTACK,next.variant(),tick,0);
        else if(next!=IDLE)HeirloomCombatClient.cancel(p,PRISM_KUNAI);
    }
    private static Sample pose(PrismMotion clip,float t,Sample from){
        Sample sample=clip==SPIN ? spinEntry(t) : clip.at(t);
        if(from==null || t>=.104f)return sample;
        if(t<=0)return from;
        Sample base=clip==SPIN ? spinEntry(0) : clip.at(0);
        float weight=Motion.smooth(t/.104f);
        var pivot=sample.pivot().enterFrom(from.pivot(),base.pivot(),weight);
        float open=from.open()+(sample.open()-from.open())*weight;
        float roll=from.main().roll()+(sample.main().roll()-from.main().roll())*weight;
        return held(pivot,open,roll,sample.off().enterFrom(from.off(),base.off(),weight))
                .resting(from.rest()+(sample.rest()-from.rest())*weight);
    }
    static void tick(Minecraft mc){
        if(mc.isPaused())return;
        LocalPlayer p=mc.player;
        if(p==null||p.isSpectator()||!p.isAlive()||p.isSleeping()||p.isUsingItem()||HeroClient.busy()) {clear();return;}
        if(!equipped(p)){
            if(owner!=p||!p.getMainHandItem().isEmpty()){clear();return;}
            if(!stowing){if(clip!=SHEATHE)play(p,SHEATHE,p.tickCount);stowing=true;}
            if(age(p,0)>=clip.duration())clear();
            return;
        }
        bind(p);
        if(!mc.options.keyUse.isDown())heavyHeld=false;
        if(clip==SPIN){
            // Either key can take over an existing turn. Finish on the next common
            // seam so that the ring, wrist, trail and catch sound stay in phase.
            if(spinHeld||inspectSpin)releaseAt=start+((p.tickCount-start)/TURN_TICKS+1)*TURN_TICKS;
            else if(p.tickCount>=releaseAt)play(p,CATCH,releaseAt);
        }
        if(clip!=SPIN&&clip!=IDLE&&age(p,0)>=clip.duration())play(p,clip==SHEATHE?DRAW:IDLE,p.tickCount);
        PrismAudio.tick(p);
    }
    static void inspectInput(LocalPlayer p,boolean down,boolean click){
        if(!click && inspectPressed<0 && !inspectSpin)return;
        var mc=Minecraft.getInstance();
        if(!equipped(p)||HeroClient.busy()
                ||p.isUsingItem()||p.isSleeping()||!mc.isWindowActive()||mc.gui.screen()!=null||mc.gui.overlay()!=null){
            inspectPressed=-1;inspectSpin=false;return;
        }
        if(click){
            bind(p);
            if(clip==SPIN && spinHeld)inspectSpin=true;
            else if(!inspectSpin && inspectPressed<0)inspectPressed=p.tickCount;
        }else if(owner!=p||slot!=p.getInventory().getSelectedSlot()||stowing){
            inspectPressed=-1;inspectSpin=false;return;
        }
        if(inspectSpin){inspectSpin=down;return;}
        // Do not launch a random-looking fraction of the next inspection while
        // waiting to distinguish a tap from a held key. Only taps use the queue.
        if(down){
            if(p.tickCount-inspectPressed<HOLD_TICKS)return;
            inspectPressed=-1;inspectSpin=true;
            if(clip!=SPIN)play(p,SPIN,p.tickCount);
            return;
        }
        inspectPressed=-1;
        if(inspector.get()!=p){ inspector=new WeakReference<>(p); nextInspect=0; }
        play(p,PrismMotion.action(Action.INSPECT,nextInspect),p.tickCount);
        nextInspect=(nextInspect+1)%PrismMotion.inspectionCount();
    }
    static void spinInput(LocalPlayer p,boolean down,boolean click){
        if(!equipped(p)||HeroClient.busy()||p.isUsingItem()||p.isSleeping()){spinHeld=false;return;}
        if(click||down&&!spinHeld){
            bind(p);
            if(inspectPressed>=0){inspectPressed=-1;inspectSpin=true;}
            if(clip!=SPIN)play(p,SPIN,p.tickCount);
        }
        spinHeld=down;
    }
    public static void attack(Minecraft mc){
        var p=mc.player;
        if(!equipped(p)||p.isUsingItem()||p.isSleeping()||HeroClient.busy()||mc.gui.screen()!=null)return;
        bind(p);int now=p.tickCount+1;
        if(now-lastCut<CUT_TICKS)return;
        if(now-lastCut>24)backwards=false;
        lastCut=now;play(p,backwards?RETURN:SWEEP,now);backwards=!backwards;
    }
    public static boolean heavy(Minecraft mc){
        var p=mc.player;
        if(!equipped(p)||p.isUsingItem()||p.isSleeping()||HeroClient.busy()||mc.gui.screen()!=null
                ||mc.gui.overlay()!=null||mc.isPaused()||!mc.isWindowActive()||mc.gameMode==null
                ||!p.getOffhandItem().isEmpty()||mc.hitResult==null||mc.hitResult.getType()==HitResult.Type.BLOCK)return false;
        if(mc.hitResult instanceof EntityHitResult hit && !(hit.getEntity() instanceof Enemy)
                && !(hit.getEntity() instanceof Player))return false;
        bind(p);
        int now=p.tickCount+1;
        if(!heavyHeld&&now-lastCut>=CUT_TICKS){
            heavyHeld=true;backwards=false;lastCut=now;
            p.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,false);
            play(p,HEAVY,now);
        }
        return true;
    }
    static void demo(LocalPlayer p,Action action,int variant){bind(p);play(p,PrismMotion.action(action,variant),p.tickCount);}
    static HeirloomPoseClient.Track track(LocalPlayer p,float partial){
        if(!equipped(p))return null;
        bind(p);
        return new HeirloomPoseClient.Track(PRISM_KUNAI,clip.channel(),clip.variant(),start,age(p,partial));
    }
    static HeirloomThirdPerson.Frame frame(HeirloomPoseClient.Track track, Player actor){
        var motion=PrismMotion.resolve(track);
        var from=actor!=null && actor==owner && motion==clip && start==track.sequence()?entry:null;
        var sample=pose(motion,track.time(),from);
        var grip=sample.main();var support=sample.off();
        return new HeirloomThirdPerson.Frame(new Vector3f(grip.x(),grip.y(),grip.z()),
                new Vector3f(support.x(),support.y(),support.z()),sample.arm(false),ArmFrame.at(support,false,false),
                (stack,out,light,free,hand)->PrismKunaiItemModel.draw(stack,out,motion,track.time(),light,
                        t->pose(motion,t,from).pivot()));
    }
    public static boolean draw(PlayerRenderState state,PoseStack stack,SubmitNodeCollector out,int light,float partial,boolean free){
        var p=Minecraft.getInstance().player;
        if(!ownsView(p)||p.isUsingItem()||HeroClient.busy()||state.avatarRenderState==null)return false;
        if(equipped(p))bind(p);
        float t=age(p,HeirloomClock.partial(p,partial));
        var motion=clip;var from=entry;var sample=pose(motion,t,from);
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        if(!state.avatarRenderState.isInvisible){
            FirstPerson.arm(state,stack,out,light,sample.arm(mirror),!mirror,.60f,.88f);
            if(free)FirstPerson.arm(state,stack,out,light,ArmFrame.at(sample.off(),false,mirror),mirror,.60f,.88f);
        }
        stack.pushPose();if(mirror)stack.scale(-1,1,1);
        PrismKunaiItemModel.draw(stack,out,motion,t,light,a->pose(motion,a,from).pivot());stack.popPose();return true;
    }
    private PrismHands(){}
}
