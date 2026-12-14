package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
import java.nio.FloatBuffer;
import java.util.Random;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.item.Item;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.sdl.SDLMouse;

public final class DuetClient implements ClientModInitializer {
    public static KeyMapping inspect;
    private static KeyMapping dorsalSpin;
    private static InputConstants.Key spinKey;
    private static final Random RANDOM=new Random();
    private static final HeirloomDrawBag BLADE_DRAWS=new HeirloomDrawBag(1,8);
    private static LocalPlayer bladeDrawnOwner;
    private static boolean bladeDrawPending;
    private static int queuedBladeDrawAttack=-1;
    private static LocalPlayer killer;
    private static int killUntil, previousStand=-1,previousCrouch=-1;
    private static LocalPlayer owner;
    private static Item ownerItem;
    static Motion.Clip clip=Motion.Clip.REST;
    static int start,variant;
    static final Carry carry=new Carry();
    private static Motion.Pose entryRight,entryLeft;
    private static boolean swinging,inspectHeld,suspended;
    private static float swingProgress;
    private static boolean requesting(LocalPlayer p) {
        return p!=null && p.isAlive() && !p.isSpectator() && isInspectable(p.getMainHandItem().getItem());
    }
    static boolean isInspectable(Item item) {
        return item==Duet.BLADES || item==Duet.GRAND_SLAM;
    }
    public static boolean isGrandSlamInspecting() {
        return clip==Motion.Clip.GRAND_SLAM_INSPECT;
    }
    @Override public void onInitializeClient(){
        FoxBladeTextureFx.init();
        ClientTickEvents.END_CLIENT_TICK.register(HeirloomCombatClient::tick);
        DorsalDaggerFx.init();
        inspect=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.apexduet.inspect", InputConstants.KEY_F,HeroClient.APEX));
        dorsalSpin=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.apexduet.dorsal_spin", InputConstants.KEY_R,HeroClient.APEX));
        spinKey=KeyMappingHelper.getBoundKeyOf(dorsalSpin);
        HeroClient.init();
        VantageEffectsClient.init();
        PathfinderCableClient.init();
        FoxCombatFxClient.init();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> OctanePov.tick(mc.player));
        ClientTickEvents.END_CLIENT_TICK.register(DuetClient::tick);
        ClientTickEvents.END_CLIENT_TICK.register(FoxBladeHands::tick);
        ClientTickEvents.END_CLIENT_TICK.register(DorsalDaggerHands::tick);
        ClientTickEvents.END_CLIENT_TICK.register(RaptorClawHands::tick);
        ClientTickEvents.END_CLIENT_TICK.register(SerpentStingHands::tick);
        ClientTickEvents.END_CLIENT_TICK.register(KunaiHands::tick);
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.PRISM_KUNAI.available()) {
            PrismSurface.init();
            ClientTickEvents.END_CLIENT_TICK.register(PrismHands::tick);
        }
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.GREATSWORD.available()) {
            GreatswordSurface.init();
            ClientTickEvents.END_CLIENT_TICK.register(GreatswordHands::tick);
        }
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.RAIKIRI.available()) {
            RaikiriSurface.init();
            ClientTickEvents.END_CLIENT_TICK.register(RaikiriHands::tick);
        }
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.SHADOW_HOOK.available()) {
            ShadowHookSurface.init();
            ClientTickEvents.END_CLIENT_TICK.register(ShadowHookHands::tick);
        }
        ClientTickEvents.END_CLIENT_TICK.register(HeirloomPoseClient::tick);
    }
    public static void input(Minecraft mc){
        if(inspect==null)return;
        HeroClient.input(mc);
        boolean clicked=inspect.consumeClick();
        while(inspect.consumeClick()){}
        boolean first=clicked && !inspectHeld;
        inspectHeld=inspect.isDown();
        if(clicked){
            LocalPlayer p=mc.player;
            if(GreatswordHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))GreatswordHands.inspect(p);
                return;
            }
            if(PrismHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p)&&!mc.isPaused())PrismHands.inspectInput(p,inspectHeld,true);
                return;
            }
            if(RaikiriHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))RaikiriHands.inspect(p);
                return;
            }
            if(ShadowHookHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))ShadowHookHands.inspect(p);
                return;
            }
            if(KunaiHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))KunaiHands.inspect(p);
                return;
            }
            if(SerpentStingHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))SerpentStingHands.inspect(p);
                return;
            }
            if(RaptorClawHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))RaptorClawHands.inspect(p);
                return;
            }
            if(DorsalDaggerHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))DorsalDaggerHands.inspect(p);
                return;
            }
            if(FoxBladeHands.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(clicked&&inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p)&&!p.isSwinging())FoxBladeHands.inspect(p);
                return;
            }
            if(OctanePov.equipped(p)&&mc.gui.screen()==null&&mc.gui.overlay()==null){
                if(clicked&&inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
                if(first&&!blocked(mc,p))OctanePov.inspect(p);return;
            }
            if(!requesting(p)||mc.gui.screen()!=null||mc.gui.overlay()!=null)return;
            if(clicked&&inspect.same(mc.options.keySwapOffhand))while(mc.options.keySwapOffhand.consumeClick()){}
            if(blocked(mc,p))return;
            if(owner!=p||ownerItem!=p.getMainHandItem().getItem())bind(p);
            if(!first||p.isSwinging())return;
            if(bladeDrawing(p)||GrandSlamHands.drawing(p))return;
            if(p.getMainHandItem().is(Duet.GRAND_SLAM)){
                play(p,Motion.Clip.GRAND_SLAM_INSPECT,
                        GrandSlamMotion.pickInspect(RANDOM,p.isSprinting(),p.isCrouching()||p.isShiftKeyDown()));
            }else play(p,Motion.Clip.DUET_RETAIL_INSPECT,chooseInspect(p));
        }
    }
    static void duetKill(LocalPlayer player){
        if(SerpentStingHands.equipped(player))SerpentStingHands.onKill(player);
        else if(RaptorClawHands.equipped(player))RaptorClawHands.onKill(player);
        else {killer=player;killUntil=player.tickCount+160;}
    }
    static void duetInspect(Minecraft mc,int style){
        LocalPlayer p=mc.player;
        if(style<0||style>=10||!requesting(p)||!p.getMainHandItem().is(Duet.BLADES)||blocked(mc,p))return;
        if(owner!=p||ownerItem!=Duet.BLADES)bind(p);
        if(bladeDrawing(p))return;
        play(p,Motion.Clip.DUET_RETAIL_INSPECT,style);
    }
    private static int chooseInspect(LocalPlayer p){
        if(killer==p&&p.tickCount<=killUntil){killer=null;return 3;}
        if(p.isCrouching()||p.isShiftKeyDown()){
            int n=previousCrouch<0?RANDOM.nextInt(3):(previousCrouch+1+RANDOM.nextInt(2))%3;
            previousCrouch=n;return 4+n;
        }
        int n=previousStand<0?RANDOM.nextInt(3):(previousStand+1+RANDOM.nextInt(2))%3;
        previousStand=n;return n;
    }
    private static boolean blocked(Minecraft mc,LocalPlayer p){
        return mc.gui.screen()!=null||mc.gui.overlay()!=null||HeroClient.busy()||p.isUsingItem();
    }
    private static void bind(LocalPlayer p){
        stopInspect();
        owner=p;ownerItem=p.getMainHandItem().getItem();swinging=p.isSwinging();suspended=false;
        swingProgress=p.getSwingAnimation(1);
        carry.reset(p.isSprinting(),p.isCrouching());
        bladeDrawPending=ownerItem==Duet.BLADES;
    }
    private static boolean bladeDrawing(LocalPlayer p){
        return owner==p&&ownerItem==Duet.BLADES&&(bladeDrawPending
                ||clip==Motion.Clip.DRAW&&elapsed(p,0)<Motion.duration(clip,variant));
    }
    private static boolean bladeStriking(LocalPlayer p){
        return owner==p&&ownerItem==Duet.BLADES&&clip==Motion.Clip.STRIKE
                &&elapsed(p,0)<Motion.duration(clip,variant);
    }
    private static void drawBlades(LocalPlayer p){
        int style;
        if(bladeDrawnOwner!=p){BLADE_DRAWS.reset();bladeDrawnOwner=p;style=0;}
        else style=BLADE_DRAWS.next(RANDOM::nextInt);
        bladeDrawPending=false;
        play(p,Motion.Clip.DRAW,style);
    }
    private static void play(LocalPlayer player, Motion.Clip next,int style){
        if(ownerItem==Duet.BLADES&&clip!=Motion.Clip.REST&&next!=Motion.Clip.DRAW){
            float t=elapsed(player,0),clock=player.tickCount*.05f;
            var right=FirstPerson.wristPose(clip,true,t,variant,carry.pose(true,0,clock));
            var left=FirstPerson.wristPose(clip,false,t,variant,carry.pose(false,0,clock));
            FirstPerson.captureBlades(clip,t,variant,right,left);
            entryRight=right;entryLeft=left;
        }else {entryLeft=entryRight=null;FirstPerson.resetBladeEntry();}
        clip=next;start=player.tickCount;variant=style;
        if(next==Motion.Clip.STRIKE)HeirloomCombatClient.begin(player,dev.apexduet.hero.HeroActionCatalog.Weapon.DUET,Action.ATTACK,style,start,0);
        else HeirloomCombatClient.cancel(player,dev.apexduet.hero.HeroActionCatalog.Weapon.DUET);
        HeirloomAudio.play(player,next,style);
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(owner!=p||ownerItem!=Duet.BLADES)return HeirloomPoseClient.carry(p,partial);
        return new HeirloomPoseClient.Track(dev.apexduet.hero.HeroActionCatalog.Weapon.DUET,
                clip.name(),variant,start,clip==Motion.Clip.REST?(p.tickCount+partial)*.05f:elapsed(p,partial));
    }
    static Motion.Pose entry(boolean right){return right?entryRight:entryLeft;}
    static void stopInspect(){
        clip=Motion.Clip.REST;entryRight=entryLeft=null;FirstPerson.resetBladeEntry();
        queuedBladeDrawAttack=-1;
        HeirloomAudio.stop();
    }
    private static void spinInput(Minecraft mc){
        boolean clicked=false;
        while(dorsalSpin!=null&&dorsalSpin.consumeClick())clicked=true;
        boolean held=false,active=false;
        if(dorsalSpin!=null){
            var key=KeyMappingHelper.getBoundKeyOf(dorsalSpin);
            if(!key.equals(spinKey)){clicked=false;spinKey=key;}
            active=!key.equals(InputConstants.UNKNOWN)
                    &&(DorsalDaggerHands.equipped(mc.player)||RaptorClawHands.equipped(mc.player)
                    ||SerpentStingHands.equipped(mc.player)||KunaiHands.equipped(mc.player)||PrismHands.equipped(mc.player)
                    ||GreatswordHands.equipped(mc.player)||RaikiriHands.equipped(mc.player)||ShadowHookHands.equipped(mc.player))
                    &&mc.isWindowActive()&&!mc.isPaused()&&mc.gui.screen()==null&&mc.gui.overlay()==null;
            if(active){
                if(key.getType()==InputConstants.Type.KEYBOARD)held=InputConstants.isKeyDown(key.getValue());
                else if(key.getType()==InputConstants.Type.MOUSE){
                    int button=key.getValue();
                    held=button>=1&&button<=32
                            &&(SDLMouse.SDL_GetMouseState((FloatBuffer)null,(FloatBuffer)null)&(1<<(button-1)))!=0;
                }
            }
        }
        DorsalDaggerHands.spinInput(mc.player,held,active&&clicked);
        RaptorClawHands.spinInput(mc.player,held,active&&clicked);
        SerpentStingHands.spinInput(mc.player,held,active&&clicked);
        KunaiHands.spinInput(mc.player,held,active&&clicked);
        PrismHands.spinInput(mc.player,held,active&&clicked);
        GreatswordHands.spinInput(mc.player,held,active&&clicked);
        RaikiriHands.spinInput(mc.player,held,active&&clicked);
        ShadowHookHands.spinInput(mc.player,held,active&&clicked);
    }
    private static void tick(Minecraft mc){
        // handleKeybinds is skipped by GUIs; poll and clear R before Hands ticks.
        spinInput(mc);
        LocalPlayer p=mc.player;
        boolean active=!mc.isPaused()&&mc.isWindowActive()&&mc.gui.screen()==null&&mc.gui.overlay()==null;
        if(!active)inspectHeld=false;
        PrismHands.inspectInput(active?p:null,active&&inspect.isDown(),false);
        if(killer!=null && (p!=killer||!p.isAlive()||p.tickCount>killUntil))killer=null;
        if(!requesting(p)){
            if(owner!=null)stopInspect();
            HeirloomAudio.forgetMovement();
            owner=null;ownerItem=null;swinging=false;
            bladeDrawPending=false;
            if(p==null||p.isAlive()&&!p.isSpectator())GrandSlamHands.tick(mc);
            return;
        }
        boolean changed=owner!=p||ownerItem!=p.getMainHandItem().getItem();
        if(changed)bind(p);
        if(HeroClient.busy()||p.isUsingItem()){
            HeirloomAudio.forgetMovement();
            suspended=true;swinging=p.isSwinging();swingProgress=p.getSwingAnimation(1);
            return;
        }
        if(mc.isPaused())return;
        suspended=false;
        if(bladeDrawPending)drawBlades(p);
        GrandSlamHands.tick(mc);
        if(p.getMainHandItem().is(Duet.BLADES)){
            carry.tick(Math.hypot(p.getX()-p.xo,p.getZ()-p.zo),p.isSprinting(),p.isCrouching(),p.onGround());
            if(blocked(mc,p))queuedBladeDrawAttack=-1;
            if(queuedBladeDrawAttack>=0&&!bladeDrawing(p)&&!bladeStriking(p)){
                int style=queuedBladeDrawAttack;queuedBladeDrawAttack=-1;play(p,Motion.Clip.STRIKE,style);
            }
            var swing=p.getCurrentSwing();
            float progress=p.getSwingAnimation(1f);
            if(!blocked(mc,p)&&p.isSwinging() && swing!=null && swing.hand()==InteractionHand.MAIN_HAND && (!swinging||progress<swingProgress)){
                int style=!p.onGround()?8:p.isCrouching()?5:p.isSprinting()?6+RANDOM.nextInt(2):RANDOM.nextInt(5);
                if(mc.hitResult instanceof BlockHitResult hit && p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock)
                    style=9;
                if(bladeDrawing(p)||bladeStriking(p))queuedBladeDrawAttack=style;
                else play(p,Motion.Clip.STRIKE,style);
            }
            swinging=p.isSwinging();swingProgress=progress;
        }else{
            swinging=false;
        }
        HeirloomAudio.tick(p);
        if(clip!=Motion.Clip.REST && elapsed(p,0)>=Motion.duration(clip,variant)
                +(clip==Motion.Clip.DRAW?Motion.DRAW_RECOVERY:0))
            stopInspect();
    }
    static float elapsed(LocalPlayer player,float partial){return Math.max(0,(player.tickCount-start+partial)/20f);}
    private static Motion.Clip demoClip(Action action,int variant){
        return switch(action){
            case FIRST_DRAW,DRAW -> Motion.Clip.DRAW;
            case INSPECT -> Motion.Clip.DUET_RETAIL_INSPECT;
            case ATTACK,KICK -> Motion.Clip.STRIKE;
            case SPECIAL -> new Motion.Clip[]{Motion.Clip.LOOK,Motion.Clip.TRIAL,Motion.Clip.TOAST,
                    Motion.Clip.SUSHI_FRONT,Motion.Clip.INSPECT_SPIN,Motion.Clip.SPRINT_SPIN,
                    Motion.Clip.PALM_SPIN,Motion.Clip.CROSS_PASS,Motion.Clip.HIGH_CATCH}[variant];
            case SPIN -> new Motion.Clip[]{Motion.Clip.INSPECT_SPIN,Motion.Clip.SPRINT_SPIN,Motion.Clip.PALM_SPIN}[variant];
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    private static int demoVariant(Action action,int variant){
        return switch(action){case FIRST_DRAW -> 0;case KICK -> 9;default -> variant;};
    }
    static float demoDuration(Action action,int variant){
        return Motion.duration(demoClip(action,variant),demoVariant(action,variant));
    }
    static void demo(LocalPlayer p,Action action,int variant){
        if(!p.getMainHandItem().is(Duet.BLADES))return;
        if(owner!=p||ownerItem!=Duet.BLADES)bind(p);
        bladeDrawnOwner=p;bladeDrawPending=false;queuedBladeDrawAttack=-1;suspended=false;
        play(p,demoClip(action,variant),demoVariant(action,variant));
    }
}
