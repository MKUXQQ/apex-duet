package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.joml.Vector3f;
import static dev.apexduet.client.KunaiMotion.*;

/** Plays the original classic Kunai tracks on Minecraft's own skinned arms. */
public final class KunaiHands {
    private static final String[] DRAWS={"draw","draw_asl","draw_braceScrape","draw_pinkySpin",
            "draw_slamDown","draw_sprinting","drawsprint_twirl","drawsprint_voidwalker"};
    private static final String[] INSPECTS={"inspect","inspect_portal","inspect_fly",
            "inspect_sweaty","inspect_file","inspect_insignia"};
    private static final HeirloomDrawBag DRAW_ORDER=new HeirloomDrawBag(0,DRAWS.length-1);
    private static final HeirloomDrawBag INSPECT_ORDER=new HeirloomDrawBag(0,INSPECTS.length);
    private static int pendingDraw=-1,lastDraw=-1;
    private static LocalPlayer owner,firstDrawOwner;
    private static net.minecraft.world.item.ItemStack heldStack;
    private static int heldSlot;
    private static Clip action,carry,queuedAttack;
    private static Sample actionEntry,carryEntry;
    private static int actionStart,carryStart,lastAttack=-100,airborneTicks,audioCycle,nextCue;
    private static int insigniaStart=-1;
    private static boolean stowing,spinning,spinHeld,spinReleaseSent;
    private static float spinStop,actionOffset,entryStart;
    private static final List<SimpleSoundInstance> sounds=new ArrayList<>();
    private static KunaiAudio.Cue[] cues=new KunaiAudio.Cue[0];

    public static boolean equipped(LocalPlayer p){
        return p!=null&&p.isAlive()&&!p.isSpectator()&&p.getMainHandItem().is(Duet.WRAITH_KUNAI);
    }

    public static boolean ownsView(LocalPlayer p){
        return equipped(p)||p!=null&&p==owner&&stowing&&p.getMainHandItem().isEmpty();
    }

    private static boolean blocked(Minecraft mc,LocalPlayer p){
        return p==null||mc.gui.screen()!=null||mc.gui.overlay()!=null||HeroClient.busy()
                ||p.isUsingItem()||p.isSleeping();
    }

    private static float age(LocalPlayer p,int start,float partial){
        return Math.max(0,(p.tickCount-start+partial)*.05f);
    }

    private static float actionAge(LocalPlayer p,float partial){return age(p,actionStart,partial)+actionOffset;}

    private static float smooth(float x){
        x=Math.clamp(x,0,1);return x*x*(3-2*x);
    }

    private static String carryName(LocalPlayer p){
        if(p.isFallFlying())return "idle_airsprint";
        if(!p.onGround()&&airborneTicks>2)return "idle_air";
        if(p.isCrouching())return Math.hypot(p.getX()-p.xo,p.getZ()-p.zo)>.24?"sprintslide":"crouch";
        return p.isSprinting()?"sprint":"idle";
    }

    private static Sample carrying(LocalPlayer p,float partial){
        float t=age(p,carryStart,partial);
        Sample pose=carry.sample(t);
        return carryEntry!=null&&t<.14f?carryEntry.mix(pose,smooth(t/.14f)):pose;
    }

    private static boolean spinAction(){return action!=null&&action.name().equals("kunai_spin");}

    private static float actionTime(float t){return spinAction()&&!spinning?Math.min(t,spinStop):t;}

    private static Sample current(LocalPlayer p,float partial){
        Sample target=carrying(p,partial);
        if(action==null)return target;
        float t=actionAge(p,partial),exit=spinAction()?spinStop:action.duration();
        Sample pose=action.sample(actionTime(t));
        float entry=action.name().startsWith("inspect")?.10f:.075f;
        if(actionEntry!=null&&t-entryStart<entry)pose=actionEntry.mix(pose,smooth((t-entryStart)/entry));
        if(!stowing&&(!spinAction()||!spinning)&&t>exit)
            pose=pose.mix(target,smooth((t-exit)/.14f));
        return pose;
    }

    private static void updateCarry(LocalPlayer p,String name){
        String before=carry.name();
        carryEntry=carrying(p,0);carry=clip(name);carryStart=p.tickCount;
        if(action!=null)return;
        String transition=switch(before){
            case "idle"->name.equals("sprint")?"idle_to_sprint":name.equals("crouch")?"regrip_to_crouch":null;
            case "sprint"->name.equals("idle")?"sprint_to_idle":name.equals("crouch")?"sprint_to_crouch":null;
            case "crouch"->name.equals("idle")?"regrip_to_idle":name.equals("sprint")?"crouch_to_sprint":null;
            default->null;
        };
        if(transition!=null){play(p,transition,false);actionEntry=carryEntry;}
    }

    public static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(p==null||!p.isAlive()||p.isSpectator()){clear();return;}
        if(mc.isPaused())return;
        if(HeroClient.busy()||p.isUsingItem()||p.isSleeping()){clear();return;}
        if(!equipped(p)){
            if(owner==p&&p.getMainHandItem().isEmpty()){
                if(!stowing){
                    queuedAttack=null;spinHeld=false;
                    play(p,p.isSprinting()?"holster_sprinting":"holster",true);stowing=true;
                }
                if(actionAge(p,0)>=action.duration())clear();
            }else if(owner!=null)clear();
            return;
        }
        bind(p);
        if(insigniaStart>=0&&age(p,insigniaStart,0)>=dev.apexduet.hero.KunaiNetwork.presentationDuration("inspect_insignia"))
            insigniaStart=-1;
        airborneTicks=p.onGround()?0:airborneTicks+1;
        String nextCarry=carryName(p);
        if(!carry.name().equals(nextCarry))updateCarry(p,nextCarry);
        tickAudio(p);
        if(action!=null&&!(spinAction()&&spinning)){
            float end=spinAction()?spinStop:action.duration();
            if(spinAction()&&!spinReleaseSent&&actionAge(p,0)>=end){
                KunaiRemoteActions.release();spinReleaseSent=true;
            }
            if(actionAge(p,0)>=end+.14f){
                // Natural recovery keeps emitted decay; a new action or switch stops it.
                if(spinAction())stopSound();
                else {cues=new KunaiAudio.Cue[0];nextCue=audioCycle=0;}
                action=null;actionEntry=null;
                if(queuedAttack!=null){String strike=queuedAttack.name();queuedAttack=null;play(p,strike,true);}
            }
        }
        if(spinHeld&&readyToSpin())startSpin(p,true);
    }

    private static void bind(LocalPlayer p){
        if(owner==p&&!stowing&&heldStack==p.getMainHandItem()&&heldSlot==p.getInventory().getSelectedSlot())return;
        clear();owner=p;heldStack=p.getMainHandItem();heldSlot=p.getInventory().getSelectedSlot();
        carry=clip(carryName(p));carryStart=p.tickCount;
        boolean first=firstDrawOwner!=p;
        if(first){DRAW_ORDER.reset();INSPECT_ORDER.reset();pendingDraw=lastDraw=-1;}
        firstDrawOwner=p;
        play(p,first?"drawfirst":nextDraw(p),false);
    }

    private static String nextDraw(LocalPlayer p){
        if(pendingDraw<0)pendingDraw=DRAW_ORDER.next(p.getRandom()::nextInt);
        int handoff=DRAWS.length-1;
        // The void handoff is a rare insert; ordinary draws retain their complete bag.
        if(lastDraw!=handoff&&p.getRandom().nextInt(40)==0)
            return DRAWS[lastDraw=handoff];
        int selected=pendingDraw;pendingDraw=-1;
        return DRAWS[lastDraw=selected];
    }

    private static boolean drawing(LocalPlayer p){
        return action!=null&&action.name().startsWith("draw")&&actionAge(p,0)<action.duration();
    }

    public static void inspect(LocalPlayer p){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p))return;
        bind(p);
        if(drawing(p)||queuedAttack!=null||action!=null&&
                (action.name().startsWith("melee_")||action.name().startsWith("inspect")))return;
        spinHeld=false;
        play(p,INSPECTS[INSPECT_ORDER.next(p.getRandom()::nextInt)],true);
    }

    private static boolean readyToSpin(){
        return !stowing&&queuedAttack==null&&(action==null||!action.name().startsWith("draw")
                &&!action.name().startsWith("melee_")&&!action.name().startsWith("inspect")&&!spinAction());
    }

    private static void startSpin(LocalPlayer p,boolean held){
        play(p,"kunai_spin",true);spinning=held;spinHeld=held;spinStop=action.duration();
    }

    public static void spinInput(LocalPlayer p,boolean held,boolean clicked){
        if(!equipped(p)||blocked(Minecraft.getInstance(),p)){spinHeld=false;return;}
        bind(p);spinHeld=held;
        if((held||clicked)&&readyToSpin())startSpin(p,held);
        else if(held&&spinAction()&&!spinning){
            // Resuming during the release blend preserves the original loop phase.
            Sample from=current(p,0);
            float phase=actionTime(actionAge(p,0));
            actionStart=p.tickCount;actionOffset=entryStart=phase;actionEntry=from;
            spinning=true;spinReleaseSent=false;
            KunaiRemoteActions.start("kunai_spin",phase);
        }
        if(!held&&spinning&&spinAction()){
            spinStop=actionAge(p,0);spinning=false;
            KunaiRemoteActions.release();spinReleaseSent=true;
        }
    }

    public static void attack(Minecraft mc){
        LocalPlayer p=mc.player;
        if(!equipped(p)||blocked(mc,p)||owner==p&&p.tickCount-lastAttack<4)return;
        bind(p);lastAttack=p.tickCount;
        String strike=mc.hitResult instanceof BlockHitResult hit
                &&p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock?"melee_doorKick"
                :!p.onGround()?p.isSprinting()?"melee_jump_airsprint":"melee_jump"
                :p.isCrouching()?carry.name().equals("sprintslide")?"melee_sliding":"melee_crouch"
                :p.isSprinting()?"melee_sprinting":p.getRandom().nextBoolean()?"melee_idle":"melee_idle_swipe";
        if(drawing(p)||action!=null&&action.name().startsWith("melee_"))queuedAttack=clip(strike);
        else play(p,strike,true);
    }

    private static void play(LocalPlayer p,String name,boolean transition){
        Sample entry=transition?current(p,0):null;
        action=clip(name);actionStart=p.tickCount;actionEntry=entry;actionOffset=entryStart=0;
        insigniaStart=name.equals("inspect_insignia")?p.tickCount:-1;
        int hitVariant=switch(name){
            case "melee_idle"->0;case "melee_idle_swipe"->1;case "melee_crouch"->2;case "melee_jump"->3;
            case "melee_jump_airsprint"->4;case "melee_sliding"->5;case "melee_sprinting"->6;case "melee_doorKick"->7;default->-1;
        };
        if(hitVariant>=0)HeirloomCombatClient.begin(p,dev.apexduet.hero.HeroActionCatalog.Weapon.WRAITH_KUNAI,dev.apexduet.hero.HeroActionCatalog.Action.ATTACK,hitVariant,actionStart,0);
        else HeirloomCombatClient.cancel(p,dev.apexduet.hero.HeroActionCatalog.Weapon.WRAITH_KUNAI);
        spinning=spinReleaseSent=false;spinStop=0;
        stopSound();cues=KunaiAudio.cues(name);nextCue=audioCycle=0;
        tickAudio(p);
        KunaiRemoteActions.start(name);
    }

    private static void stopSound(){
        var manager=Minecraft.getInstance().getSoundManager();
        for(var sound:sounds)manager.stop(sound);
        sounds.clear();cues=new KunaiAudio.Cue[0];nextCue=audioCycle=0;
    }

    private static void tickAudio(LocalPlayer p){
        if(action==null||cues.length==0)return;
        float time=actionAge(p,0);
        if(spinAction()){
            if(!spinning)time=Math.min(time,spinStop);
            int cycle=(int)(time/action.duration());
            if(cycle!=audioCycle){
                var manager=Minecraft.getInstance().getSoundManager();
                for(var sound:sounds)manager.stop(sound);
                sounds.clear();audioCycle=cycle;nextCue=0;
            }
            time-=cycle*action.duration();
        }
        while(nextCue<cues.length&&cues[nextCue].seconds()<=time+1e-5f){
            String event=cues[nextCue++].event();
            var sound=new SimpleSoundInstance(Duet.id(event),SoundSource.PLAYERS,.83f,1f,
                    p.getRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
            sounds.add(sound);Minecraft.getInstance().getSoundManager().play(sound);
        }
    }

    private static void clear(){
        if(owner!=null)KunaiRemoteActions.clear();
        stopSound();owner=null;heldStack=null;action=carry=queuedAttack=null;actionEntry=carryEntry=null;
        stowing=spinning=spinHeld=spinReleaseSent=false;spinStop=actionOffset=entryStart=0;lastAttack=-100;airborneTicks=0;
        insigniaStart=-1;
    }

    public static boolean draw(PlayerRenderState state,PoseStack poses,SubmitNodeCollector out,
                               int light,float partial,boolean supportFree){
        Minecraft mc=Minecraft.getInstance();LocalPlayer p=mc.player;
        if(!ownsView(p)||HeroClient.busy()||p.isUsingItem()||state.avatarRenderState==null)return false;
        partial=HeirloomClock.partial(p,partial);
        if(owner!=p||stowing&&equipped(p))bind(p);
        Sample pose=current(p,partial);
        boolean mirror=state.avatarRenderState.mainArm==HumanoidArm.LEFT;
        if(!state.avatarRenderState.isInvisible){
            boolean slim=state.avatarRenderState.skin!=null&&state.avatarRenderState.skin.model()
                    ==net.minecraft.world.entity.player.PlayerModelType.SLIM;
            // The Voidwalker prop is the giver's separate white glove. Keep the
            // player's receiving hand visible underneath it during the transfer;
            // hiding this arm made the glove look like it was the player's hand.
            drawArm(state,poses,out,light,pose.right(),true,mirror,slim);
            if(supportFree)drawArm(state,poses,out,light,pose.left(),false,mirror,slim);
        }
        poses.pushPose();if(mirror)poses.scale(-1,1,1);
        KunaiItemModel.draw(poses,out,pose,presentationClip(),presentationTime(p,partial),light);
        poses.popPose();return true;
    }

    private static Vector3f reflected(Vector3f p,boolean mirror){return new Vector3f(mirror?-p.x:p.x,p.y,p.z);}

    private static void drawArm(PlayerRenderState state,PoseStack poses,SubmitNodeCollector out,int light,
                                Hand hand,boolean main,boolean mirror,boolean slim){
        ArmFrame frame=armFrame(hand,main,mirror,slim);
        if(frame==null||frame.z()>-.035f)return;
        float length=Math.clamp(hand.joint().distance(hand.wrist())*3.95f,.42f,.64f);
        FirstPerson.arm(state,poses,out,light,frame,main!=mirror,.48f,length);
    }

    static ArmFrame armFrame(Hand hand,boolean main,boolean mirror,boolean slim){
        Vector3f joint=reflected(hand.joint(),mirror),wrist=reflected(hand.wrist(),mirror);
        Vector3f y=new Vector3f(joint).sub(reflected(hand.elbow(),mirror));
        if(y.lengthSquared()<1e-8f)return null;
        y.normalize();Vector3f x=new Vector3f(joint).sub(reflected(hand.littleFinger(),mirror));
        x.fma(-x.dot(y),y);
        if(x.lengthSquared()<1e-6f){x.set(Math.abs(y.x)<.8f?1:0,Math.abs(y.x)<.8f?0:1,0);x.fma(-x.dot(y),y);}
        // Vanilla's right-arm +X points towards the index/thumb side, not the pinky.
        // Reversing both transverse axes keeps a right-handed frame and puts the skin palm on the grip.
        boolean skinRight=main!=mirror;if(!skinRight)x.negate();x.normalize();
        Vector3f z=new Vector3f(x).cross(y).normalize();
        float width=.48f,length=Math.clamp(joint.distance(wrist)*3.95f,.42f,.64f);
        float outer=(slim?1.02f:1.48f)*width/16f;
        Vector3f origin=new Vector3f(joint).fma(skinRight?outer:-outer,x).fma(-1.2f*length/16f,y);
        return new ArmFrame(origin.x,origin.y,origin.z,
                x.x,x.y,x.z,y.x,y.y,y.z,z.x,z.y,z.z);
    }

    static KunaiRemoteActions.View localView(LocalPlayer p,float partial){
        if(owner!=p||carry==null||!ownsView(p))return null;
        partial=HeirloomClock.partial(p,partial);
        return new KunaiRemoteActions.View(current(p,partial),presentationClip(),presentationTime(p,partial));
    }

    private static Clip presentationClip(){
        return action!=null?action:insigniaStart>=0?clip("inspect_insignia"):null;
    }

    private static float presentationTime(LocalPlayer player,float partial){
        return action!=null?actionTime(actionAge(player,partial)):insigniaStart>=0?age(player,insigniaStart,partial):0;
    }

    static String demoTrack(dev.apexduet.hero.HeroActionCatalog.Action action,int variant){
        return switch(action){
            case FIRST_DRAW -> "drawfirst";
            case DRAW -> DRAWS[variant];
            case INSPECT -> INSPECTS[variant];
            case ATTACK -> new String[]{"melee_idle","melee_idle_swipe","melee_crouch","melee_jump",
                    "melee_jump_airsprint","melee_sliding","melee_sprinting","melee_doorKick"}[variant];
            case KICK -> "melee_doorKick";
            case SPECIAL -> "drawsprint_voidwalker";
            case SPIN -> "kunai_spin";
            case SHEATHE -> variant==0?"holster":"holster_sprinting";
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    static float demoDuration(dev.apexduet.hero.HeroActionCatalog.Action action,int variant){
        return clip(demoTrack(action,variant)).duration();
    }
    static void demo(LocalPlayer p,dev.apexduet.hero.HeroActionCatalog.Action requested,int variant){
        bind(p);queuedAttack=null;spinHeld=false;stowing=false;
        play(p,demoTrack(requested,variant),true);
        if(spinAction())spinStop=action.duration();
    }
    private KunaiHands(){}
}
