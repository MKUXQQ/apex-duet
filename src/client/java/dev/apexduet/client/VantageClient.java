package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.VantageAbilities;
import dev.apexduet.hero.VantageMarks;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

public final class VantageClient {
    private static KeyMapping sight, magnify;
    private static boolean tacticalDown, jumpDown, capturesUse, scopeIntent, longZoom;
    private static int tacticalStart=-1, pendingUntil=-1, slot=-1;
    private static long jumpUsed;
    private static float zoom=1, oldZoom=1;

    static void init(KeyMapping switchSight,KeyMapping switchZoom) {
        sight=switchSight; magnify=switchZoom;
        ClientPlayNetworking.registerGlobalReceiver(VantageMarks.Packet.TYPE,(msg,ctx)->{
            var level=ctx.client().level;
            if (level!=null && level.dimension().identifier().equals(msg.dimension()))
                VantageOverlay.replace(level,msg.marks());
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR,Duet.id("vantage_lens"),VantageOverlay::lens);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,Duet.id("vantage_team_marks"),VantageOverlay::markers);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,Duet.id("vantage_echo_guidance"),VantageOverlay::echo);
    }

    private static boolean active(Minecraft mc) {
        return mc.player!=null && mc.level!=null && mc.player.isAlive() && !mc.player.isSpectator() && Heroes.state(mc.player).vantage();
    }
    public static boolean rifle() {
        var mc=Minecraft.getInstance();
        return active(mc) && VantageAbilities.rifleDrawn(mc.player);
    }
    public static boolean scoped() {
        var mc=Minecraft.getInstance();
        return active(mc) && mc.gui.screen()==null && mc.gui.overlay()==null && !HudChoices.active() && !SupplyReserveClient.active()
                && (pendingUntil>=mc.player.tickCount?scopeIntent:VantageAbilities.state(mc.player).aiming());
    }
    public static boolean blockUse() { return capturesUse || rifle() || scoped(); }
    public static boolean blockAttack() { return rifle() || scoped() || HudChoices.active(); }
    private static void aim(Minecraft mc,boolean on) {
        scopeIntent=on; pendingUntil=mc.player.tickCount+12;
        HeroClient.send(on?VantageAbilities.ADS_ON:VantageAbilities.ADS_OFF);
    }
    private static void aimAction(Minecraft mc,boolean mark) {
        if (ClientPlayNetworking.canSend(HeroNetwork.VantageAim.TYPE))
            ClientPlayNetworking.send(new HeroNetwork.VantageAim(mark,mc.player.getXRot(),mc.player.getYRot()));
    }

    static void input(Minecraft mc,boolean tactical,boolean ultimate,boolean suppress) {
        var p=mc.player; var s=VantageAbilities.state(p);
        if (slot!=-1 && slot!=p.getInventory().getSelectedSlot()) {
            if (scoped()) aim(mc,false);
        }
        slot=p.getInventory().getSelectedSlot();
        if (ultimate) {
            if (scoped()) aim(mc,false);
            longZoom=false;
            HeroClient.send(VantageAbilities.RIFLE);
        }
        if (tactical && !tacticalDown && tacticalStart < 0) tacticalStart = p.tickCount;
        tacticalDown = HeroClient.tactical.isDown();
        if (tacticalStart>=0) {
            if (mc.options.keyShift.isDown() || p.isShiftKeyDown()) {
                HeroClient.send(VantageAbilities.RECALL);
                tacticalStart=-1;
            } else if (!tacticalDown) {
                HeroClient.send(VantageAbilities.PLACE);
                tacticalStart=-1;
            } else if (p.tickCount-tacticalStart>=5) {
                HeroClient.send(VantageAbilities.LAUNCH);
                tacticalStart=-1;
            }
        }
        boolean jump=mc.options.keyJump.isDown();
        if (jump && !jumpDown) tryEchoJump(mc);
        jumpDown=jump;
        while (sight.consumeClick()) if (s.rifleDrawn() && scoped()) HeroClient.send(VantageAbilities.SIGHT);
        while (magnify.consumeClick()) if (s.rifleDrawn() && scoped() && !s.canted()) longZoom=!longZoom;

        if (!mc.options.keyUse.isDown()) capturesUse=false;
        if (!suppress && (rifle() || scoped() || VantageAbilities.canOpenLens(p) && !worldInteraction(mc))) {
            while (mc.options.keyUse.consumeClick()) {
                capturesUse=true;
                if (!scoped()) aim(mc,true);
                else if (p.isShiftKeyDown()) aim(mc,false);
                else aimAction(mc,true);
            }
        }
    }

    static long jumpRemaining(Minecraft mc) {
        if (!active(mc) || !mc.isWindowActive() || mc.gui.screen()!=null || mc.gui.overlay()!=null
                || HudChoices.active() || SupplyReserveClient.active()) return 0;
        long until=VantageAbilities.state(mc.player).jumpUntil();
        return until==jumpUsed ? 0 : Math.max(0,until-mc.level.getGameTime());
    }

    private static void tryEchoJump(Minecraft mc) {
        if (jumpRemaining(mc)<=0) return;
        jumpUsed=VantageAbilities.state(mc.player).jumpUntil();
        HeroClient.send(VantageAbilities.DOUBLE_JUMP);
    }

    // Also catch a physical tap released between simulation ticks without consuming vanilla's jump binding.
    public static void jumpPress(Minecraft mc,long window) {
        if (window==mc.getWindow().handle()) tryEchoJump(mc);
    }

    // Let the first click operate doors, storage, traders and mounts. Once scoped, use is exclusively the marker.
    private static boolean worldInteraction(Minecraft mc) {
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity e)
            return !(e instanceof net.minecraft.world.entity.monster.Enemy) && !(e instanceof net.minecraft.world.entity.player.Player);
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK) return false;
        var state=mc.level.getBlockState(hit.getBlockPos());
        return state.hasBlockEntity() || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BEDS) || state.is(Blocks.LEVER)
                || state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.STONECUTTER) || state.is(Blocks.ANVIL)
                || state.is(Blocks.GRINDSTONE) || state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.CARTOGRAPHY_TABLE) || state.is(Blocks.LOOM);
    }
    public static boolean attack(Minecraft mc) {
        if (HudChoices.active()) return true;
        if (!active(mc)) return false;
        if (rifle()) { aimAction(mc,false); return true; }
        if (scoped()) { aim(mc,false); return true; }
        return false;
    }
    static void tick(Minecraft mc,boolean usable) {
        if (!usable || HudChoices.active() || SupplyReserveClient.active()) {
            if (active(mc) && (scopeIntent || pendingUntil<mc.player.tickCount && VantageAbilities.state(mc.player).aiming()))
                aim(mc,false);
            tacticalStart=-1;
            tacticalDown=HeroClient.tactical.isDown();
            jumpDown=mc.options.keyJump.isDown();
            while (sight.consumeClick()) {}
            while (magnify.consumeClick()) {}
        } else if (pendingUntil>=0 && VantageAbilities.state(mc.player).aiming()==scopeIntent) pendingUntil=-1;
        if (!mc.options.keyUse.isDown()) capturesUse=false;
        oldZoom=zoom;
        float target=scoped() ? magnification() : 1;
        zoom=Mth.lerp(.58f,zoom,target);
        if (Math.abs(zoom-target)<.02f) zoom=target;
    }
    static float magnification() {
        var mc=Minecraft.getInstance();
        if (!active(mc)) return 1;
        var s=VantageAbilities.state(mc.player);
        return !s.rifleDrawn()?3:s.canted()?2:longZoom?8:4;
    }
    public static float fov(float base,float partial) {
        var mc=Minecraft.getInstance();
        if (!active(mc) || mc.getCameraEntity()!=mc.player || mc.gui.screen()!=null) return base;
        float factor=Mth.lerp(partial,oldZoom,zoom);
        if (factor<=1.001f) return base;
        return (float)Math.toDegrees(2*Math.atan(Math.tan(Math.toRadians(base)*.5)/factor))
                *(1+.045f*VantageHands.opticKick(partial));
    }
    static void resetInput() {
        tacticalStart=pendingUntil=slot=-1; capturesUse=scopeIntent=longZoom=false; oldZoom=zoom=1;
        tacticalDown=HeroClient.tactical!=null && HeroClient.tactical.isDown();
        jumpDown=Minecraft.getInstance().options.keyJump.isDown();
        jumpUsed=0;
    }
    private VantageClient() {}
}
