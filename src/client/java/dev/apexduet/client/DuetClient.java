package dev.apexduet.client;

import dev.apexduet.Duet;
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

public final class DuetClient implements ClientModInitializer {
    public static KeyMapping inspect;
    private static KeyMapping dorsalSpin;
    private static final Random RANDOM=new Random();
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
        DorsalDaggerFx.init();
        inspect=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.apexduet.inspect", InputConstants.KEY_F,HeroClient.APEX));
        dorsalSpin=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.apexduet.dorsal_spin", InputConstants.KEY_R,HeroClient.APEX));
        HeroClient.init();
        VantageEffectsClient.init();
        FoxCombatFxClient.init();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> OctanePov.tick(mc.player));
        ClientTickEvents.END_CLIENT_TICK.register(DuetClient::tick);
        ClientTickEvents.END_CLIENT_TICK.register(FoxBladeHands::tick);
        ClientTickEvents.END_CLIENT_TICK.register(DorsalDaggerHands::tick);
    }
    public static void input(Minecraft mc){
        if(inspect==null)return;
        HeroClient.input(mc);
        boolean spinClicked=false;
        while(dorsalSpin!=null&&dorsalSpin.consumeClick())spinClicked=true;
        if(spinClicked&&DorsalDaggerHands.equipped(mc.player))DorsalDaggerHands.spin(mc.player);
        boolean clicked=inspect.consumeClick();
        while(inspect.consumeClick()){}
        boolean first=clicked && !inspectHeld;
        inspectHeld=inspect.isDown();
        if(clicked){
            LocalPlayer p=mc.player;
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
            if(p.getMainHandItem().is(Duet.GRAND_SLAM)){
                play(p,Motion.Clip.GRAND_SLAM_INSPECT,
                        GrandSlamMotion.pickInspect(RANDOM,p.isSprinting(),p.isCrouching()||p.isShiftKeyDown()));
            }else play(p,Motion.Clip.DUET_RETAIL_INSPECT,chooseInspect(p));
        }
    }
    static void duetKill(LocalPlayer player){killer=player;killUntil=player.tickCount+160;}
    static void duetInspect(Minecraft mc,int style){
        LocalPlayer p=mc.player;
        if(style<0||style>=10||!requesting(p)||!p.getMainHandItem().is(Duet.BLADES)||blocked(mc,p))return;
        if(owner!=p||ownerItem!=Duet.BLADES)bind(p);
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
        HeirloomAudio.play(player,next,style);
    }
    static Motion.Pose entry(boolean right){return right?entryRight:entryLeft;}
    static void stopInspect(){
        clip=Motion.Clip.REST;entryRight=entryLeft=null;FirstPerson.resetBladeEntry();
        HeirloomAudio.stop();
    }
    private static void tick(Minecraft mc){
        LocalPlayer p=mc.player;
        if(killer!=null && (p!=killer||!p.isAlive()||p.tickCount>killUntil))killer=null;
        if(!requesting(p)){
            if(owner!=null)stopInspect();
            HeirloomAudio.forgetMovement();
            owner=null;ownerItem=null;swinging=false;
            if(p==null||p.isAlive()&&!p.isSpectator())GrandSlamHands.tick(mc);
            return;
        }
        boolean changed=owner!=p||ownerItem!=p.getMainHandItem().getItem();
        if(changed)bind(p);
        if(blocked(mc,p)){
            if(!suspended)stopInspect();
            HeirloomAudio.forgetMovement();
            suspended=true;swinging=p.isSwinging();swingProgress=p.getSwingAnimation(1);
            return;
        }
        if(mc.isPaused())return;
        suspended=false;
        if(changed&&ownerItem==Duet.BLADES)
            play(p,Motion.Clip.DRAW,Motion.drawStyle(RANDOM,!p.onGround()));
        GrandSlamHands.tick(mc);
        if(p.getMainHandItem().is(Duet.BLADES)){
            carry.tick(Math.hypot(p.getX()-p.xo,p.getZ()-p.zo),p.isSprinting(),p.isCrouching(),p.onGround());
            var swing=p.getCurrentSwing();
            float progress=p.getSwingAnimation(1f);
            if(p.isSwinging() && swing!=null && swing.hand()==InteractionHand.MAIN_HAND && (!swinging||progress<swingProgress)){
                int style=!p.onGround()?8:p.isCrouching()?5:p.isSprinting()?6+RANDOM.nextInt(2):RANDOM.nextInt(5);
                if(mc.hitResult instanceof BlockHitResult hit && p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock)
                    style=9;
                play(p,Motion.Clip.STRIKE,style);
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
}
