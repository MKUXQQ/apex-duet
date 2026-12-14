package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.client.GreatswordMotion.Clip;
import dev.apexduet.client.Motion.Pose;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.SupplyItem;
import java.lang.ref.WeakReference;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.joml.Matrix4f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;
import static dev.apexduet.client.GreatswordMotion.Clip.*;
import static dev.apexduet.hero.HeroActionCatalog.Weapon.GREATSWORD;

public final class GreatswordHands {
    private static WeakReference<LocalPlayer> firstDraw = new WeakReference<>(null);
    private static LocalPlayer owner;
    private static int slot, start, lastSwing, drawIndex;
    private static boolean inspectCell, nextBackhand;
    private static boolean held, stowing, reverse;
    private static Clip current = IDLE;
    private static Rig entry;
    record Rig(Pose sword, Pose main, Pose off) {}

    public static boolean equipped(LocalPlayer p) {
        return GREATSWORD.available() && p != null && p.isAlive() && !p.isSpectator()
                && GREATSWORD.matches(p.getMainHandItem());
    }
    public static boolean ownsView(LocalPlayer p) {
        return equipped(p) || p != null && owner == p && stowing && p.isAlive() && !p.isSpectator()
                && p.getMainHandItem().isEmpty() && age(p,0) < SHEATHE.duration();
    }
    private static float age(LocalPlayer p,float partial) { return Math.max(0,(p.tickCount-start+partial)*.05f); }
    private static void clear() {
        if (owner != null) GreatswordAudio.stop();
        owner = null;
        stowing = held = reverse = false;
        current = IDLE;
        entry = null;
    }
    private static void bind(LocalPlayer p) {
        if (owner == p && !stowing && slot == p.getInventory().getSelectedSlot()) return;
        clear();
        owner = p;
        slot = p.getInventory().getSelectedSlot();
        lastSwing = -100;
        start = p.tickCount;
        if (firstDraw.get() != p) {
            firstDraw = new WeakReference<>(p);
            drawIndex = 0;
            inspectCell = nextBackhand = false;
            current = FIRST_DRAW;
        } else if (p.isSprinting()) {
            // The running takes of #2 and #9 both finish in the two-hand carry.
            current = nextBackhand ? BACKHAND : RUN_DRAW;
            nextBackhand = !nextBackhand;
        } else {
            current = GreatswordMotion.action(Action.DRAW,drawIndex);
            drawIndex = (drawIndex+1)%(TWIRL.variant()+1);
        }
        GreatswordAudio.start(p,current,start);
    }
    static Rig pose(Clip clip,float t,Rig from) {
        Pose target = GreatswordMotion.sample(clip,true,t);
        Pose off = GreatswordMotion.sample(clip,false,t);
        float duration = clip.carry() ? .16f : clip==SPIN ? .125f : .105f;
        if (from==null || t>=duration) return new Rig(target,GreatswordMotion.palm(clip,t,target),off);
        if (t<=0) return from;
        float weight = Motion.smooth(t/duration);
        Pose start = GreatswordMotion.sample(clip,true,0);
        Pose sword = GreatswordMotion.transition(from.sword,start,target,weight);
        // Preserve any gap between an airborne grip and the palm until the new hold takes over.
        Pose main = GreatswordMotion.palm(clip,t,sword);
        Pose initialPalm = GreatswordMotion.palm(clip,0,start);
        float u=1-weight;
        main = main.shift((from.main.x()-from.sword.x()-initialPalm.x()+start.x())*u,
                (from.main.y()-from.sword.y()-initialPalm.y()+start.y())*u,
                (from.main.z()-from.sword.z()-initialPalm.z()+start.z())*u,0,0,0);
        float twist = (float)Math.sin(Math.toRadians(from.main.roll()))*u
                + (float)Math.sin(Math.toRadians(GreatswordMotion.palm(clip,t,target).roll()))*weight;
        main = new Pose(main.x(),main.y(),main.z(),0,0,(float)Math.toDegrees(Math.asin(Math.clamp(twist,-1,1))));
        return new Rig(sword,main,off.enterFrom(from.off,GreatswordMotion.sample(clip,false,0),weight));
    }
    private static void play(LocalPlayer p,Clip next,int tick) {
        float t = age(p,tick-p.tickCount);
        entry = pose(current,t,entry);
        current = next;
        start = tick;
        GreatswordAudio.start(p,next,start);
        if (next.channel().equals("ATTACK"))
            HeirloomCombatClient.begin(p,GREATSWORD,Action.ATTACK,next.variant(),tick,0);
        else if (!next.carry()) HeirloomCombatClient.cancel(p,GREATSWORD);
    }
    static void tick(Minecraft mc) {
        if (mc.isPaused()) return;
        var p = mc.player;
        if (p == null || !p.isAlive() || p.isSpectator() || p.isSleeping() || p.isUsingItem() || HeroClient.busy()) {
            clear();
            return;
        }
        if (!equipped(p)) {
            if (owner != p || !p.getMainHandItem().isEmpty()) { clear(); return; }
            if (!stowing) {
                if (current != SHEATHE) play(p,SHEATHE,p.tickCount);
                stowing = true;
            }
            if (age(p,0) >= SHEATHE.duration()) clear();
            return;
        }
        bind(p);
        Clip carry = p.isCrouching() || p.isShiftKeyDown() ? CROUCH : p.isSprinting() ? SPRINT : IDLE;
        if (current.carry()) {
            if (current != carry) play(p,carry,p.tickCount);
        } else if (current == SPIN) {
            int ticks = Math.round(SPIN.duration()*20);
            if (!held && p.tickCount > start && (p.tickCount-start)%ticks == 0) play(p,carry,p.tickCount);
        } else if (age(p,0) >= current.duration()) {
            play(p,current == SHEATHE ? DRAW : carry,p.tickCount);
        }
        GreatswordAudio.tick(p);
    }
    static void inspect(LocalPlayer p) {
        bind(p);
        play(p,inspectCell ? CELL : INSPECT,p.tickCount+1);
        inspectCell = !inspectCell;
    }
    static void spinInput(LocalPlayer p,boolean down,boolean click) {
        if (!equipped(p) || p.isUsingItem() || p.isSleeping() || HeroClient.busy()) { held=false; return; }
        if ((click || down && !held) && (owner != p || current != SPIN)) {
            bind(p);
            play(p,SPIN,p.tickCount);
        }
        held = down;
    }
    public static void attack(Minecraft mc) {
        var p = mc.player;
        if (!equipped(p) || p.isUsingItem() || p.isSleeping() || HeroClient.busy() || mc.gui.screen() != null) return;
        bind(p);
        int now = p.tickCount+1;
        if (now-lastSwing < 11) return;
        if (now-lastSwing > 30) reverse=false;
        lastSwing = now;
        boolean door = mc.hitResult instanceof BlockHitResult hit
                && p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock;
        boolean low = p.isCrouching() || p.isShiftKeyDown();
        Clip swing = door ? low || p.isSprinting() ? reverse ? SPIN_CUT : THRUST : KICK
                : !p.onGround() ? AIR : low ? reverse ? LOW_CUT : PUSH
                : p.isSprinting() ? reverse ? RUN_LIFT : RUN_CUT : reverse ? RETURN : SLASH;
        play(p,swing,now);
        reverse = !reverse;
    }
    static void demo(LocalPlayer p,Action action,int variant) {
        bind(p);
        play(p,GreatswordMotion.action(action,variant),p.tickCount);
    }
    static HeirloomPoseClient.Track track(LocalPlayer p,float partial) {
        if (!equipped(p)) return null;
        bind(p);
        return new HeirloomPoseClient.Track(GREATSWORD,current.channel(),current.variant(),start,age(p,partial));
    }
    static Clip resolve(HeirloomPoseClient.Track track) {
        return switch (track.clip()) {
            case "ATTACK", "DRAW", "INSPECT" -> GreatswordMotion.action(Action.valueOf(track.clip()),track.variant());
            default -> Clip.valueOf(track.clip());
        };
    }
    static HeirloomThirdPerson.Frame frame(HeirloomPoseClient.Track track,Player actor) {
        Clip clip = resolve(track);
        boolean local = actor != null && actor == owner && current == clip && start == track.sequence();
        Rig rig = pose(clip,track.time(),local ? entry : null);
        Pose sword = rig.sword, main = rig.main, off = rig.off;
        return new HeirloomThirdPerson.Frame(new Vector3f(main.x(),main.y(),main.z()),
                new Vector3f(off.x(),off.y(),off.z()),ArmFrame.at(main,true,false),ArmFrame.at(off,false,false),
                (stack,out,light,free,hand)->drawProps(stack,out,light,clip,track.time(),sword,free));
    }
    private static void drawProps(PoseStack poses,SubmitNodeCollector out,int light,Clip clip,float t,Pose sword,boolean free) {
        GreatswordItemModel.draw(poses,out,light,sword,clip,t);
        if (clip != CELL || !free) return;
        Pose cell = GreatswordMotion.cell(t);
        GreatswordCellFx.submit(poses,out,cell,t);
        if (cell == null) return;
        poses.pushPose();
        poses.translate(cell.x(),cell.y(),cell.z());
        poses.rotate(cell.rotation());
        poses.scale(.53f,.53f,.53f);
        var rest = new Matrix4f();
        SupplyItemModel.model(SupplyItem.Kind.SHIELD_CELL).draw(poses,out,light,OverlayTexture.NO_OVERLAY,rest,rest);
        poses.popPose();
    }
    public static boolean draw(PlayerRenderState state,PoseStack poses,SubmitNodeCollector out,int light,float partial,boolean free) {
        var p = Minecraft.getInstance().player;
        if (!ownsView(p) || p.isUsingItem() || p.isSleeping() || HeroClient.busy() || state.avatarRenderState == null) return false;
        if (equipped(p)) bind(p);
        float t = age(p,HeirloomClock.partial(p,partial));
        Rig rig = pose(current,t,entry);
        Pose sword = rig.sword, main = rig.main;
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        if (!state.avatarRenderState.isInvisible) {
            if (current == KICK) FirstPerson.kickNormalized(state,poses,out,light,t / .90f,mirror);
            FirstPerson.arm(state,poses,out,light,ArmFrame.at(main,true,mirror),!mirror,.60f,.88f);
            if (free) FirstPerson.arm(state,poses,out,light,ArmFrame.at(rig.off,false,mirror),mirror,.60f,.88f);
        }
        poses.pushPose();
        if (mirror) poses.scale(-1,1,1);
        drawProps(poses,out,light,current,t,sword,free);
        poses.popPose();
        return true;
    }
    private GreatswordHands() {}
}
