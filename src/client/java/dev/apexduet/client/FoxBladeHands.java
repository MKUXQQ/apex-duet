package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import static dev.apexduet.client.FoxBladeMotion.Clip;
import static dev.apexduet.client.Motion.Pose;

public final class FoxBladeHands {
    private static LocalPlayer owner;
    private static Clip clip=Clip.IDLE;
    private static SoundInstance sound;
    private static final int LIGHT_CADENCE=10;
    private static int start, slot, lastLight=-100, lightWindow, swingStep, queuedLight;
    private static final FoxBladeCarry carry=new FoxBladeCarry();
    private static boolean heavyHeld, stowing;
    private static java.lang.ref.WeakReference<LocalPlayer> previousDraw=new java.lang.ref.WeakReference<>(null);
    private static boolean litDraw;
    private static Pose entryRight,entryLeft,entryRightBlade,entryLeftBlade;
    private static float age(LocalPlayer p,float partial){return Math.max(0,(p.tickCount-start+partial)*.05f);}
    static boolean equipped(LocalPlayer p){
        return p!=null && p.isAlive() && !p.isSpectator() && p.getMainHandItem().is(Duet.FOX_BLADES);
    }
    public static boolean sheathing(LocalPlayer p){
        return p!=null&&owner==p&&stowing&&clip==Clip.SHEATHE&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().isEmpty()
                &&age(p,0)<FoxBladeMotion.duration(Clip.SHEATHE);
    }
    public static boolean ownsView(LocalPlayer p){
        return p!=null&&owner==p&&(!stowing&&equipped(p)&&slot==p.getInventory().getSelectedSlot()||sheathing(p));
    }
    private static void beginDraw(LocalPlayer p){
        carry.reset(p.onGround(),p.isCrouching());
        resetLights();
        litDraw=previousDraw.get()==p;
        if(!litDraw)previousDraw=new java.lang.ref.WeakReference<>(p);
        play(p,litDraw?Clip.REDRAW:Clip.DRAW,"draw",p.tickCount);
    }
    private static boolean busy(Minecraft mc,LocalPlayer p){
        return mc.gui.screen()!=null||mc.gui.overlay()!=null||p.isUsingItem()||HeroClient.busy();
    }
    private static void stopSound(){
        if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound);
        sound=null;
    }
    private static boolean blockedByCast(Minecraft mc,LocalPlayer p){
        return busy(mc,p)||p.isSleeping();
    }
    static Pose sampleWrist(boolean right,float time){
        return FoxBladeMotion.joined(clip,right,right?entryRight:entryLeft,time);
    }
    static Pose sampleBlade(boolean right,float time){
        return FoxBladeMotion.bladeJoined(clip,right,right?entryRightBlade:entryLeftBlade,time);
    }
    static Pose displayed(boolean blade,boolean right,float t,LocalPlayer player,float partial){
        Pose pose=blade?sampleBlade(right,t):sampleWrist(right,t);
        if(clip==Clip.SHEATHE)return pose;
        float blend=clip==Clip.IDLE?1:Motion.smooth((t-FoxBladeMotion.duration(clip)+.10f)/.10f);
        if(blend<=0)return pose;
        var offset=carry.at(right,partial,(player.tickCount+partial)*.05f);
        var shifted=blade?offset.blade(pose):offset.hand(pose);
        return blend>=1?shifted:blade?Pose.mixShortest(pose,shifted,blend):Pose.mix(pose,shifted,blend);
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer player,float partial){
        if(!equipped(player))return null;
        if(!ownsView(player))beginDraw(player);
        return new HeirloomPoseClient.Track(Weapon.FOX_BLADES,clip.name(),0,start,age(player,partial));
    }
    static void demo(LocalPlayer player,Action action,int variant){
        Clip next=switch(action){
            case FIRST_DRAW -> Clip.DRAW;
            case DRAW -> variant==0?Clip.DRAW:Clip.REDRAW;
            case INSPECT,SPECIAL -> Clip.INSPECT;
            case ATTACK -> switch(variant){case 0->Clip.SLASH_RIGHT;case 1->Clip.SLASH_LEFT;default->Clip.COMBO_FINISH;};
            case HEAVY -> Clip.HEAVY;
            case SHEATHE -> Clip.SHEATHE;
            default -> null;
        };
        resetLights();
        if(next!=null&&next.equip())litDraw=next==Clip.REDRAW;
        if(next==Clip.SHEATHE)beginSheathe(player);
        else if(next!=null)playInput(player,next,switch(next){
            case DRAW,REDRAW -> "draw";case INSPECT -> "inspect";case HEAVY -> "heavy";
            case SLASH_LEFT -> "swing_2";case COMBO_FINISH -> "swing_3";
            default -> "swing_1";
        });
    }
    static float demoDuration(Action action,int variant){
        Clip clip=switch(action){
            case FIRST_DRAW -> Clip.DRAW;
            case DRAW -> variant==0?Clip.DRAW:Clip.REDRAW;
            case INSPECT,SPECIAL -> Clip.INSPECT;
            case ATTACK -> switch(variant){case 0->Clip.SLASH_RIGHT;case 1->Clip.SLASH_LEFT;default->Clip.COMBO_FINISH;};
            case HEAVY -> Clip.HEAVY;
            case SHEATHE -> Clip.SHEATHE;
            default -> null;
        };
        return clip==null?0:FoxBladeMotion.duration(clip);
    }
    static FoxBladeVfx.Wrist bladeHistory(boolean right){
        Clip captured=clip;
        Pose from=right?entryRightBlade:entryLeftBlade;
        return t->FoxBladeMotion.bladeJoined(captured,right,from,t);
    }
    private static void clearEntry(){
        entryRight=entryLeft=entryRightBlade=entryLeftBlade=null;
    }
    private static void playInput(LocalPlayer p,Clip next,String suffix){
        // handleKeybinds runs before the player ticks. The next rendered interval
        // starts at tickCount+1; stamping the old tick would skip 50 ms of the draw-back.
        play(p,next,suffix,p.tickCount+1);
    }
    private static void play(LocalPlayer p,Clip next,String suffix,int startTick){
        boolean sameOwner=p==owner;
        float previous=age(p,startTick-p.tickCount);
        float partial=Math.clamp(startTick-p.tickCount,0,1);
        Pose priorRight=sameOwner?displayed(false,true,previous,p,partial):null;
        Pose priorLeft=sameOwner?displayed(false,false,previous,p,partial):null;
        Pose priorRightBlade=sameOwner?displayed(true,true,previous,p,partial):null;
        Pose priorLeftBlade=sameOwner?displayed(true,false,previous,p,partial):null;
        stopSound();
        owner=p;clip=next;start=startTick;stowing=false;slot=p.getInventory().getSelectedSlot();
        int variant=strikeVariant(next);
        if(variant>=0)HeirloomCombatClient.begin(p,Weapon.FOX_BLADES,
                next==Clip.HEAVY?Action.HEAVY:Action.ATTACK,variant,startTick,0);
        else HeirloomCombatClient.cancel(p,Weapon.FOX_BLADES);
        entryRight=next.equip()?null:priorRight;
        entryLeft=next.equip()?null:priorLeft;
        entryRightBlade=next.equip()?null:priorRightBlade;
        entryLeftBlade=next.equip()?null:priorLeftBlade;
        sound=new SimpleSoundInstance(Duet.id("fox_blades."+suffix),SoundSource.PLAYERS,.91f,1f,
                SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        Minecraft.getInstance().getSoundManager().play(sound);
    }
    static int strikeVariant(Clip next){
        return switch(next){
            case SLASH_RIGHT,HEAVY -> 0;
            case SLASH_LEFT -> 1;
            case COMBO_FINISH -> 2;
            default -> -1;
        };
    }
    private static void beginSheathe(LocalPlayer p){
        float t=age(p,0);
        Pose priorRight=displayed(false,true,t,p,0),priorLeft=displayed(false,false,t,p,0);
        Pose priorRightBlade=displayed(true,true,t,p,0),priorLeftBlade=displayed(true,false,t,p,0);
        stopSound();owner=p;clip=Clip.SHEATHE;start=p.tickCount+1;
        entryRight=priorRight;entryLeft=priorLeft;
        entryRightBlade=priorRightBlade;entryLeftBlade=priorLeftBlade;
    }
    private static void resetLights(){
        lastLight=-100;lightWindow=0;swingStep=0;queuedLight=0;
    }
    static void inspect(LocalPlayer p){resetLights();playInput(p,Clip.INSPECT,"inspect");}
    public static void light(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)||blockedByCast(mc,p))return;
        int tick=p.tickCount+1;
        if(owner!=p||tick-lastLight>lightWindow||!p.getOffhandItem().isEmpty())resetLights();
        if(tick-lastLight<LIGHT_CADENCE){
            queuedLight=Math.min(2,queuedLight+1);
            return;
        }
        startLight(p,tick);
    }
    private static void startLight(LocalPlayer p,int tick){
        switch(swingStep){
            case 0 -> play(p,Clip.SLASH_RIGHT,"swing_1",tick);
            case 1 -> play(p,Clip.SLASH_LEFT,"swing_2",tick);
            default -> play(p,Clip.COMBO_FINISH,"swing_3",tick);
        }
        // Preserve the next cut if the player waits to see the entire palm roll.
        lightWindow=(int)Math.ceil(FoxBladeMotion.duration(clip)*20f)+30;
        lastLight=tick;swingStep=(swingStep+1)%3;
    }
    public static boolean heavy(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)||mc.gameMode==null||!p.getOffhandItem().isEmpty()||blockedByCast(mc,p)
                ||mc.hitResult==null||mc.hitResult.getType()==HitResult.Type.BLOCK)return false;
        // Vanilla retains right-click on containers, animals, villagers, mounts and the real offhand.
        if(mc.hitResult instanceof EntityHitResult hit && (!(hit.getEntity() instanceof Enemy)
                && !(hit.getEntity() instanceof Player)))return false;
        if(heavyHeld||clip==Clip.HEAVY&&owner==p&&age(p,0)<.60f)return true;
        heavyHeld=true;
        p.swing(InteractionHand.MAIN_HAND,net.minecraft.world.item.component.SwingAnimation.DEFAULT,false);
        playInput(p,Clip.HEAVY,"heavy");
        resetLights();
        return true;
    }
    static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)){
            if(owner==p&&p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().isEmpty()&&!stowing){
                if(clip!=Clip.SHEATHE)beginSheathe(p);
                stowing=true;
            }
            if(owner!=null&&!sheathing(p)){
                stopSound();owner=null;clip=Clip.IDLE;stowing=false;clearEntry();
            }
            heavyHeld=false;resetLights();
            return;
        }
        if(mc.isPaused())return;
        if(!mc.options.keyUse.isDown())heavyHeld=false;
        if(blockedByCast(mc,p)){
            stopSound();clip=Clip.IDLE;clearEntry();
            resetLights();
            return;
        }
        if(!ownsView(p))beginDraw(p);
        carry.tick((float)Math.hypot(p.getX()-p.xo,p.getZ()-p.zo),p.isSprinting(),p.isCrouching(),p.onGround());
        if(!p.getOffhandItem().isEmpty())resetLights();
        if(queuedLight>0&&p.tickCount-lastLight>=LIGHT_CADENCE){
            // Schedule contact when this queued swing actually starts.
            --queuedLight;
            startLight(p,p.tickCount);
        }
        if(clip!=Clip.IDLE&&age(p,0)>=FoxBladeMotion.duration(clip)){
            clip=Clip.IDLE;clearEntry();
            // Let the recorded decay finish; switching items or starting another clip stops it immediately.
        }
    }
    public static boolean draw(PlayerRenderState state,PoseStack p,SubmitNodeCollector c,int light,float partial,boolean supportFree){
        var mc=Minecraft.getInstance();
        var player=mc.player;
        if(!ownsView(player)){
            // A slot change can be rendered before END_CLIENT_TICK observes it.
            if(!equipped(player)||mc.isPaused()||blockedByCast(mc,player))return false;
            beginDraw(player);
        }
        float time=age(player,partial);
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        for(int h=0;h<2;h++){
            boolean right=h==1;
            if(!right&&!supportFree)continue;
            Pose wrist=displayed(false,right,time,player,partial);
            Pose blade=displayed(true,right,time,player,partial);
            if(!state.avatarRenderState.isInvisible){
                FirstPerson.arm(state,p,c,light,FoxBladeTurn.arm(wrist,right,mirror),right!=mirror,.62f);
            }
            p.pushPose();
            if(mirror)p.scale(-1,1,1);
            if(clip!=Clip.IDLE)FoxBladeEffects.trail(p,c,clip,right,time);
            p.translate(blade.x(),blade.y(),blade.z());p.rotate(blade.rotation());
            float s=FoxBladeMotion.SCALE;p.scale(s,s,s);
            FoxBladeItemModel.submitBlade(p,c,light,right,clip,time,litDraw);
            FoxBladeEffects.aura(p,c,clip,right,time,litDraw);
            p.popPose();
        }
        return true;
    }
    private FoxBladeHands(){}
}
