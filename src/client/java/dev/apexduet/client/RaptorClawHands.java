package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.Duet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.joml.Vector3f;
import static dev.apexduet.client.RaptorClawMotion.*;

public final class RaptorClawHands {
    private static final String[] DRAWS = {"draw", "draw_sharp", "draw_spin", "draw_open_spin",
            "draw_fingerspin", "draw_backhand_spin", "draw_brspinflick", "draw_allan",
            "draw_sprinting", "draw_sprinting_flick", "draw_sprinting_flickforward",
            "draw_sprint_toss", "drawsprint_thumbswitch", "draw_airsprint"};
    private static final HeirloomDrawBag DRAW_ORDER = new HeirloomDrawBag(0, DRAWS.length);
    private static final String[] INSPECTS = {"inspect_generic", "inspect_cellspin", "inspect_brepicspin",
            "inspect_holo", "inspect_oops", "inspect_oopsSIKE"};
    private static final String[] STRIKES = {"melee_idle", "melee_idle_swipe", "melee_brinandout"};
    private static final String[] CROUCH_STRIKES = {"melee_crouch_stab", "melee_crouch_friendly"};
    private static final String[] AIR_STRIKES = {"melee_jump", "melee_jump_kick"};
    private static LocalPlayer owner, firstDrawOwner;
    private static Clip action, carry, queuedAttack;
    private static Sample actionEntry, carryEntry;
    private static final int[] inspectOrder = new int[INSPECTS.length];
    private static int actionStart, carryStart, nextInspect = INSPECTS.length, previousInspect = -1, lastAttack = -100;
    private static boolean stowing, spinning, inspectQueued;
    private static float spinStop;
    private static SimpleSoundInstance sound;
    private static int airborneTicks;

    public static boolean equipped(LocalPlayer p) {
        return p != null && p.isAlive() && !p.isSpectator() && p.getMainHandItem().is(Duet.RAPTOR_CLAW);
    }

    public static boolean ownsView(LocalPlayer p) {
        return equipped(p) || p != null && p == owner && stowing && p.getMainHandItem().isEmpty();
    }

    private static boolean blocked(Minecraft mc, LocalPlayer p) {
        return mc.gui.screen() != null || mc.gui.overlay() != null || HeroClient.busy() || p.isUsingItem();
    }

    private static float age(LocalPlayer p, int start, float partial) {
        return Math.max(0, (p.tickCount - start + partial) * .05f);
    }

    private static String carryName(LocalPlayer p) {
        if (p.isFallFlying()) return "idle_airsprint";
        if (!p.onGround() && airborneTicks > 2) return "idle_air";
        if (p.isCrouching()) {
            double speed = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
            return speed > .24 ? "sprintslide" : "crouch";
        }
        if (p.isSprinting()) return "sprint";
        return "idle_01";
    }

    private static float blend(float x) {
        x = Math.clamp(x, 0, 1);
        return x*x*(3-2*x);
    }

    private static Sample carrying(LocalPlayer p, float partial) {
        float t = age(p, carryStart, partial);
        Sample next = carry.sample(t);
        if (carryEntry != null && t < .14f) next = carryEntry.mix(next, blend(t/.14f));
        if (carry.name().equals("idle_01") && p.getDeltaMovement().horizontalDistanceSqr() > .0004) {
            Sample step = clip("idle_02").sample(t);
            return next.mix(step, .28f);
        }
        return next;
    }

    static Sample current(LocalPlayer p, float partial) {
        if(owner!=p||carry==null)return clip(carryName(p)).sample((p.tickCount+partial)*.05f);
        Sample target = carrying(p, partial);
        if (action == null) return target;
        float t = age(p, actionStart, partial);
        float sampledTime = actionTime(t);
        Sample pose = action.sample(sampledTime);
        float entryTime = action.name().startsWith("inspect") ? .13f : .085f;
        if (actionEntry != null && t < entryTime) pose = actionEntry.mix(pose, blend(t/entryTime));
        boolean finished = !stowing && (!action.loop() || !spinning);
        float exit = action.name().equals("raptor_spin") ? spinStop : action.duration();
        if (finished && t > exit) return pose.mix(target, blend((t-exit)/.13f));
        return pose;
    }

    private static float actionTime(float time) {
        return !spinning && action.name().equals("raptor_spin") ? Math.min(time, spinStop) : time;
    }

    static void tick(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()) {
            clear();
            return;
        }
        if (mc.isPaused() || HeroClient.busy() || player.isUsingItem()) return;
        if (!equipped(player)) {
            if (player == owner && player.getMainHandItem().isEmpty()) {
                if (!stowing) {
                    play(player, player.isSprinting() ? "holster_sprinting" : "holster", true);
                    stowing = true;
                }
                if (age(player, actionStart, 0) >= action.duration()) clear();
            } else if (owner != null) clear();
            return;
        }
        if (mc.isPaused()) return;
        bind(player);
        airborneTicks = player.onGround() ? 0 : airborneTicks + 1;
        String nextCarry = carryName(player);
        if (!carry.name().equals(nextCarry)) updateCarry(player, nextCarry);
        if (action != null && !(spinning && action.name().equals("raptor_spin"))
                && age(player, actionStart, 0) >= (action.name().equals("raptor_spin") ? spinStop : action.duration()) + .13f) {
            if (queuedAttack != null) {
                String strike = queuedAttack.name();
                queuedAttack = null;
                play(player, strike, true);
            } else if (inspectQueued) {
                playInspect(player);
            } else {
                action = null;
                actionEntry = null;
            }
        }
    }

    private static void updateCarry(LocalPlayer p, String name) {
        String before = carry.name();
        carryEntry = carrying(p, 0);
        carry = clip(name);
        carryStart = p.tickCount;
        if (action != null) return;
        String transition = switch (before) {
            case "idle_01" -> name.equals("sprint") ? "idle_to_sprint" : name.equals("crouch") ? "idle_to_crouch" : null;
            case "sprint" -> name.equals("idle_01") ? "sprint_to_idle" : null;
            case "crouch" -> name.equals("idle_01") ? "crouch_to_idle" : null;
            default -> null;
        };
        if (transition != null) {
            play(p, transition, false);
            actionEntry = carryEntry;
        }
    }

    private static void bind(LocalPlayer p) {
        if (owner == p && !stowing) return;
        clear();
        owner = p;
        carry = clip(carryName(p));
        carryStart = p.tickCount;
        boolean first = firstDrawOwner != p;
        if (first) DRAW_ORDER.reset();
        String draw = first ? "drawfirst" : DRAWS[DRAW_ORDER.next(p.getRandom()::nextInt)];
        firstDrawOwner = p;
        play(p, draw, false);
    }

    static void inspect(LocalPlayer p) {
        if (!equipped(p) || blocked(Minecraft.getInstance(), p)) return;
        bind(p);
        if (action != null && (action.name().startsWith("draw") || action.name().startsWith("melee_")
                || action.name().startsWith("inspect"))) {
            inspectQueued = true;
            return;
        }
        playInspect(p);
    }

    private static void playInspect(LocalPlayer p) {
        inspectQueued = false;
        if (nextInspect == inspectOrder.length) {
            for (int i = 0; i < inspectOrder.length; i++) inspectOrder[i] = i;
            for (int i = inspectOrder.length - 1; i > 0; i--) swapInspect(i, p.getRandom().nextInt(i + 1));
            if (inspectOrder[0] == previousInspect) swapInspect(0, 1 + p.getRandom().nextInt(inspectOrder.length - 1));
            nextInspect = 0;
        }
        previousInspect = inspectOrder[nextInspect++];
        play(p, INSPECTS[previousInspect], true);
    }

    private static void swapInspect(int a, int b) {
        int clip = inspectOrder[a];
        inspectOrder[a] = inspectOrder[b];
        inspectOrder[b] = clip;
    }

    static void spinInput(LocalPlayer p, boolean held, boolean tapped) {
        if (!equipped(p) || blocked(Minecraft.getInstance(),p)) {
            spinning = false;
            return;
        }
        if (held || tapped) {
            bind(p);
            boolean alreadySpinning = action != null && action.name().equals("raptor_spin") && spinning;
            boolean ready = !inspectQueued && (action == null || !action.name().startsWith("melee_")
                    && !action.name().startsWith("draw") && !action.name().startsWith("inspect"));
            if (!alreadySpinning && ready) {
                play(p,"raptor_spin",true);
                spinStop = action.duration();
            }
        }
        if (!held && spinning && action != null && action.name().equals("raptor_spin"))
            spinStop = age(p,actionStart,0) + .035f;
        spinning = held;
    }

    public static void attack(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (!equipped(p) || blocked(mc, p) || (owner == p && p.tickCount-lastAttack<4)) return;
        bind(p);
        lastAttack = p.tickCount;
        String strike = mc.hitResult instanceof BlockHitResult hit &&
                        p.level().getBlockState(hit.getBlockPos()).getBlock() instanceof DoorBlock ? "melee_door_stab"
                : !p.onGround() ? (p.isSprinting() ? "melee_jump_airsprint" : pick(p, AIR_STRIKES))
                : p.isCrouching() ? (carry.name().equals("sprintslide") ? "melee_sliding" : pick(p, CROUCH_STRIKES))
                : p.isSprinting() ? (p.getRandom().nextBoolean() ? "melee_sprinting" : "melee_sprinting02")
                : pick(p, STRIKES);
        if (action != null && (action.name().startsWith("melee_") || drawing(p)))
            queuedAttack = clip(strike);
        else play(p, strike, true);
    }

    public static void onKill(LocalPlayer p) {
        if (owner != p || !equipped(p) || drawing(p)) return;
        if (p.getRandom().nextInt(8) == 0) play(p,"melee_fingergun",true);
    }

    private static boolean drawing(LocalPlayer p) {
        return action != null && action.name().startsWith("draw")
                && age(p, actionStart, 0) < action.duration();
    }

    private static String pick(LocalPlayer p, String[] choices) {
        return choices[p.getRandom().nextInt(choices.length)];
    }

    private static void play(LocalPlayer p, String name, boolean transition) {
        Sample entry = transition ? current(p, 0) : null;
        action = clip(name);
        actionStart = p.tickCount;
        int hitVariant=switch(name){
            case "melee_idle"->0;case "melee_idle_swipe"->1;case "melee_brinandout"->2;
            case "melee_crouch_stab"->3;case "melee_crouch_friendly"->4;case "melee_jump"->5;
            case "melee_jump_kick"->6;case "melee_door_stab"->7;case "melee_jump_airsprint"->8;
            case "melee_sliding"->9;case "melee_sprinting"->10;case "melee_sprinting02"->11;default->-1;
        };
        if(hitVariant>=0)HeirloomCombatClient.begin(p,dev.apexduet.hero.HeroActionCatalog.Weapon.RAPTOR_CLAW,dev.apexduet.hero.HeroActionCatalog.Action.ATTACK,hitVariant,actionStart,0);
        else HeirloomCombatClient.cancel(p,dev.apexduet.hero.HeroActionCatalog.Weapon.RAPTOR_CLAW);
        actionEntry = entry;
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
        String key = RaptorClawAudio.event(name);
        sound = key == null ? null : new SimpleSoundInstance(SoundEvent.createVariableRangeEvent(Duet.id(key)),
                SoundSource.PLAYERS, .83f, 1f, p.getRandom(), p.getX(), p.getY(), p.getZ());
        if (sound != null) Minecraft.getInstance().getSoundManager().play(sound);
    }

    private static void clear() {
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
        sound = null;
        owner = null;
        action = carry = queuedAttack = null;
        actionEntry = carryEntry = null;
        stowing = spinning = inspectQueued = false;
        spinStop = 0;
        lastAttack = -100;
        airborneTicks = 0;
    }

    public static boolean draw(PlayerRenderState state, PoseStack p, SubmitNodeCollector out,
                               int light, float partial, boolean supportFree) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!ownsView(player) || HeroClient.busy() || player.isUsingItem()) return false;
        partial=HeirloomClock.partial(player,partial);
        bindIfNeeded(player);
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        Sample sample = current(player, partial);
        if (!state.avatarRenderState.isInvisible) {
            boolean slim = state.avatarRenderState.skin.model() == net.minecraft.world.entity.player.PlayerModelType.SLIM;
            drawArm(state, p, out, light, sample.right(), true, mirror, slim);
            if (supportFree) drawArm(state, p, out, light, sample.left(), false, mirror, slim);
        }
        float t = action == null ? 0 : age(player,actionStart,partial);
        Bone[] holo = action == null ? null : action.hologram(t);
        float opacity = holo == null ? 0 : blend((t-.68f)/.27f) * blend((action.duration()-.38f-t)/.4f);
        float[] smear = action == null ? null : action.smear(actionTime(t));
        if (smear != null && action.name().equals("raptor_spin") && !spinning)
            smear[0] *= 1-blend((t-spinStop)/.10f);
        p.pushPose();
        if (mirror) p.scale(-1,1,1);
        RaptorClawItemModel.draw(p,out,sample,holo,opacity,smear);
        if (action != null && action.name().equals("inspect_cellspin"))
            RaptorClawItemModel.drawCell(p,out,light,sample,t,action.duration());
        p.popPose();
        return true;
    }

    private static void bindIfNeeded(LocalPlayer p) {
        if (owner != p) bind(p);
    }

    private static Vector3f reflected(Vector3f source, boolean mirror) {
        return new Vector3f(mirror ? -source.x : source.x, source.y, source.z);
    }

    private static void drawArm(PlayerRenderState state, PoseStack poses, SubmitNodeCollector out, int light,
                                Hand hand, boolean main, boolean mirror, boolean slim) {
        ArmFrame frame = armFrame(hand, main, mirror, slim);
        if (frame == null) return;
        FirstPerson.arm(state, poses, out, light, frame, main != mirror, main ? .44f : .48f,
                armLength(hand));
    }

    static ArmFrame armFrame(Hand hand, boolean main, boolean mirror, boolean slim) {
        Vector3f joint = reflected(hand.joint(), mirror);
        Vector3f wrist = reflected(hand.wrist(), mirror);
        Vector3f elbow = reflected(hand.elbow(), mirror);
        Vector3f lateral = reflected(hand.littleFinger(), mirror).sub(joint);
        Vector3f y = new Vector3f(joint).sub(elbow).normalize();
        Vector3f x = lateral.fma(-lateral.dot(y), y);
        if (x.lengthSquared() < .000001f) {
            boolean useHorizontal = Math.abs(y.x) < .8f;
            x.set(useHorizontal ? 1 : 0, useHorizontal ? 0 : 1, 0);
            x.fma(-x.dot(y), y);
        }
        boolean skinRight = main != mirror;
        if (!skinRight) x.negate();
        x.normalize();
        Vector3f z = new Vector3f(x).cross(y).normalize();
        float width = main ? .44f : .48f;
        float length = armLength(hand);
        float outer = (slim ? 1.02f : 1.48f) * width / 16f;
        // The end corner represents the base of the index. The distal index transform
        // and detached weapon remain in their own original tracks.
        Vector3f origin = new Vector3f(joint).fma(skinRight ? outer : -outer, x)
                .fma(-1.2f * length / 16f, y);
        return new ArmFrame(origin.x,origin.y,origin.z,
                x.x,x.y,x.z,y.x,y.y,y.z,z.x,z.y,z.z);
    }

    private static float armLength(Hand hand) {
        return Math.clamp(hand.joint().distance(hand.wrist()) * 3.95f, .41f, .64f);
    }

    static String demoTrack(dev.apexduet.hero.HeroActionCatalog.Action action,int variant){
        return switch(action){
            case FIRST_DRAW -> "drawfirst";case DRAW -> DRAWS[variant];case INSPECT -> INSPECTS[variant];
            case ATTACK -> new String[]{"melee_idle","melee_idle_swipe","melee_brinandout",
                    "melee_crouch_stab","melee_crouch_friendly","melee_jump","melee_jump_kick",
                    "melee_door_stab","melee_jump_airsprint","melee_sliding","melee_sprinting","melee_sprinting02"}[variant];
            case KICK -> "melee_door_stab";case SPECIAL -> "melee_fingergun";
            case SPIN -> "raptor_spin";case SHEATHE -> "holster";
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    static float demoDuration(dev.apexduet.hero.HeroActionCatalog.Action action,int variant){
        return clip(demoTrack(action,variant)).duration();
    }
    static void demo(LocalPlayer p,dev.apexduet.hero.HeroActionCatalog.Action requested,int variant){
        bind(p);queuedAttack=null;inspectQueued=false;spinning=false;stowing=false;
        play(p,demoTrack(requested,variant),true);
        spinStop=action.duration();
    }
    static HeirloomPoseClient.Track thirdPerson(LocalPlayer p,float partial){
        if(owner!=p||carry==null)return HeirloomPoseClient.carry(p,partial);
        return new HeirloomPoseClient.Track(dev.apexduet.hero.HeroActionCatalog.Weapon.RAPTOR_CLAW,
                action==null?carry.name():action.name(),0,action==null?carryStart:actionStart,
                action==null?age(p,carryStart,partial):actionTime(age(p,actionStart,partial)));
    }
    private RaptorClawHands() {}
}
