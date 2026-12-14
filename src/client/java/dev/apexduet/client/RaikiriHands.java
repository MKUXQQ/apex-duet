package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.hero.ApexAudio;
import dev.apexduet.hero.HeroActionCatalog.Action;
import java.util.Locale;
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
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3f;

import static dev.apexduet.client.RaikiriMotion.*;
import static dev.apexduet.hero.HeroActionCatalog.Weapon.RAIKIRI;

public final class RaikiriHands {
    static final float SPIN_BLEND = .12f;
    private static LocalPlayer owner;
    private static int slot, start, lastCut, nextSound, releaseAt;
    private static boolean stowing, spinHeld, heavyHeld;
    private static RaikiriMotion clip = IDLE;
    private static Sample entry;
    private static SoundInstance sound;

    static boolean equipped(LocalPlayer p) {
        return p != null && p.isAlive() && !p.isSpectator() && RAIKIRI.matches(p.getMainHandItem());
    }
    public static boolean ownsView(LocalPlayer p) {
        return equipped(p) || p != null && p == owner && stowing && p.isAlive() && !p.isSpectator()
                && p.getMainHandItem().isEmpty() && age(p,0) < SHEATHE.duration();
    }
    private static float age(LocalPlayer p, float partial) {
        return Math.max(0,(p.tickCount-start+partial)*.05f);
    }
    private static void stop() {
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
        sound = null;
    }
    private static void clear() {
        stop(); owner = null; clip = IDLE; entry = null;
        stowing = spinHeld = heavyHeld = false;
        lastCut = -100;
    }
    private static void bind(LocalPlayer p) {
        if (owner == p && !stowing && slot == p.getInventory().getSelectedSlot()) return;
        clear(); owner = p; slot = p.getInventory().getSelectedSlot(); play(p,DRAW,p.tickCount);
    }
    private static boolean blocked(Minecraft mc, LocalPlayer p) {
        return p.isUsingItem() || p.isSleeping() || HeroClient.busy() || mc.gui.screen()!=null
                || mc.gui.overlay()!=null || mc.isPaused() || !mc.isWindowActive();
    }
    static Sample pose(RaikiriMotion action,float t,Sample from) {
        if (action == IDLE && from != null && from.turning()) return finishSpin(from,t);
        Sample current = action.at(t);
        if (from == null) return current;
        float blend = switch (action) {
            case SLASH, RETURN, DIAGONAL, HEAVY -> .077f;
            case SPIN -> SPIN_BLEND;
            case IDLE -> .18f;
            default -> .12f;
        };
        return t >= blend ? current : current.enterFrom(from,action.at(0),Motion.smooth(t/blend));
    }
    private static void play(LocalPlayer p,RaikiriMotion action,int tick) {
        entry = action == DRAW ? null : pose(clip,age(p,tick-p.tickCount),entry);
        clip = action; start = tick;
        stop(); nextSound = tick;
        if (action == SPIN) releaseAt = start + 10;
        if (action == HEAVY || action == SLASH || action == RETURN || action == DIAGONAL)
            HeirloomCombatClient.begin(p,RAIKIRI,action == HEAVY ? Action.HEAVY : Action.ATTACK,action.variant(),tick,0);
        else HeirloomCombatClient.cancel(p,RAIKIRI);
    }
    private static void cue(LocalPlayer p) {
        if (p.tickCount < nextSound || clip == IDLE || clip == SHEATHE) return;
        nextSound = clip == SPIN ? nextSound + 10 : Integer.MAX_VALUE;
        stop();
        var event = ApexAudio.get("raikiri." + clip.name().toLowerCase(Locale.ROOT));
        if (event == null) return;
        sound = new SimpleSoundInstance(event.location(),SoundSource.PLAYERS,.86f,1f,
                SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        Minecraft.getInstance().getSoundManager().play(sound);
    }
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || !p.isAlive() || p.isSpectator() || p.isSleeping() || p.isUsingItem() || HeroClient.busy()) {
            clear(); return;
        }
        if (mc.isPaused()) return;
        if (!equipped(p)) {
            if (owner != p || !p.getMainHandItem().isEmpty()) { clear(); return; }
            if (!stowing) { play(p,SHEATHE,p.tickCount); stowing = true; }
            if (age(p,0) >= SHEATHE.duration()) clear();
            return;
        }
        bind(p);
        if (!mc.options.keyUse.isDown()) heavyHeld = false;
        if (clip == SPIN) {
            if (spinHeld) releaseAt = start + ((p.tickCount-start)/10+1)*10;
            else if (p.tickCount >= releaseAt) play(p,IDLE,releaseAt);
        } else if (clip != IDLE && age(p,0) >= clip.duration()) {
            play(p,clip == SHEATHE ? DRAW : IDLE,p.tickCount);
        }
        cue(p);
    }
    static void inspect(LocalPlayer p) { bind(p); play(p,INSPECT,p.tickCount+1); }
    static void spinInput(LocalPlayer p,boolean down,boolean click) {
        if (!equipped(p) || blocked(Minecraft.getInstance(),p)) { spinHeld = false; return; }
        if (click || down && !spinHeld) {
            bind(p);
            if (clip != SPIN) play(p,SPIN,p.tickCount);
        }
        spinHeld = down;
    }
    public static void attack(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (!equipped(p) || blocked(mc,p)) return;
        bind(p);
        int tick = p.tickCount+1;
        if (tick-lastCut < 9) return;
        play(p,clip.nextCut(age(p,1)),tick);
        lastCut = tick;
    }
    public static boolean heavy(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (!equipped(p) || blocked(mc,p) || mc.gameMode == null || !p.getOffhandItem().isEmpty()
                || mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.BLOCK) return false;
        if (mc.hitResult instanceof EntityHitResult hit && !(hit.getEntity() instanceof Enemy)
                && !(hit.getEntity() instanceof Player)) return false;
        bind(p);
        if (!heavyHeld && p.tickCount+1-lastCut >= 9) {
            heavyHeld = true; lastCut = p.tickCount+1;
            p.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,false);
            play(p,HEAVY,lastCut);
        }
        return true;
    }
    static void demo(LocalPlayer p,Action action,int variant) {
        bind(p); play(p,RaikiriMotion.action(action,variant),p.tickCount);
    }
    static HeirloomPoseClient.Track track(LocalPlayer p,float partial) {
        if (!equipped(p) || HeroClient.busy()) return null;
        bind(p);
        return new HeirloomPoseClient.Track(RAIKIRI,clip.channel(),clip.variant(),start,age(p,partial));
    }
    static HeirloomThirdPerson.Frame frame(HeirloomPoseClient.Track track,Player actor) {
        var action = resolve(track);
        Sample from = actor == null ? null : actor instanceof LocalPlayer
                ? actor == owner && action == clip && start == track.sequence() ? entry : null
                : RaikiriRemote.entry(actor,track,action);
        var sample = pose(action,track.time(),from);
        var right = sample.mainWrist(actor == null || actor.getOffhandItem().isEmpty()); var left = sample.off();
        return new HeirloomThirdPerson.Frame(new Vector3f(right.x(),right.y(),right.z()),
                new Vector3f(left.x(),left.y(),left.z()),RaikiriArms.at(right,sample.blade(),true,false),
                RaikiriArms.at(left,sample.blade(),false,false),
                (stack,out,light,free,hand) -> RaikiriItemModel.draw(stack,out,light,action,track.time(),sample,free,t -> pose(action,t,from)));
    }
    public static boolean draw(PlayerRenderState state,PoseStack stack,SubmitNodeCollector out,int light,float partial,boolean free) {
        var p = Minecraft.getInstance().player;
        if (!ownsView(p) || p.isUsingItem() || HeroClient.busy() || state.avatarRenderState == null) return false;
        if (equipped(p)) bind(p);
        float time = age(p,HeirloomClock.partial(p,partial));
        var action = clip; var from = entry; var sample = pose(action,time,from);
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        if (!state.avatarRenderState.isInvisible) {
            FirstPerson.arm(state,stack,out,light,RaikiriArms.at(sample.mainWrist(free),sample.blade(),true,mirror),!mirror,.68f,.72f);
            if (free) FirstPerson.arm(state,stack,out,light,RaikiriArms.at(sample.off(),sample.blade(),false,mirror),mirror,.68f,.72f);
        }
        stack.pushPose();
        if (mirror) stack.scale(-1,1,1);
        RaikiriItemModel.draw(stack,out,light,action,time,sample,free,t -> pose(action,t,from));
        stack.popPose();
        return true;
    }
    private RaikiriHands() {}
}
