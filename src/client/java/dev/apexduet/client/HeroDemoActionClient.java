package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog;
import dev.apexduet.hero.HeirloomCombat;
import dev.apexduet.hero.HeroNetwork;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

/** Receives server-triggered demos and applies their tick-interpolated pose to rendered player arms. */
public final class HeroDemoActionClient {
    public record ActiveAction(HeroActionCatalog.Weapon weapon, HeroActionCatalog.Action action, int variant,
                               float time, float duration) {}
    private record Playback(HeroActionCatalog.Weapon weapon, HeroActionCatalog.Action action, int variant,
                            long startTick, float duration) {}
    private record Frame(HeroActionCatalog.Weapon weapon, HeroActionCatalog.Action action, int variant, float progress) {}

    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create(() -> "apexduet:hero_demo_action");
    private static final Map<UUID, Playback> ACTIONS = new HashMap<>();
    private static ClientLevel world;
    private static boolean initialized;

    public static void init() {
        if (initialized) return;
        initialized = true;
        ClientPlayNetworking.registerGlobalReceiver(HeroNetwork.DemoAction.TYPE, (packet, context) -> {
            var client = context.client();
            HeroActionCatalog.Weapon weapon = HeroActionCatalog.Weapon.byId(packet.weaponId());
            HeroActionCatalog.Action action = HeroActionCatalog.Action.byId(packet.actionId());
            if (client.level == null || !client.level.dimension().identifier().equals(packet.dimension())
                    || weapon == null || !weapon.available() || action == null
                    || !HeroActionCatalog.validVariant(weapon, action, packet.variant())) return;
            useWorld(client.level);
            float duration = duration(weapon, action, packet.variant());
            if ((client.level.getGameTime() - packet.startTick()) * .05f >= duration) return;
            ACTIONS.put(packet.playerId(), new Playback(weapon, action, packet.variant(), packet.startTick(), duration));
            if (client.player != null && client.player.getUUID().equals(packet.playerId())
                    && weapon.matches(client.player.getMainHandItem())) {
                HeirloomCombatClient.demonstration(() -> { switch (weapon) {
                    case DUET -> DuetClient.demo(client.player, action, packet.variant());
                    case FOX_BLADES -> FoxBladeHands.demo(client.player, action, packet.variant());
                    case GRAND_SLAM -> GrandSlamHands.demo(client.player, action, packet.variant());
                    case BUTTERFLY_KNIFE -> OctanePov.demo(client.player, action, packet.variant());
                    case DORSAL_DAGGER -> DorsalDaggerHands.demo(client.player, action, packet.variant());
                    case RAPTOR_CLAW -> RaptorClawHands.demo(client.player, action, packet.variant());
                    case SERPENT_STING -> SerpentStingHands.demo(client.player, action, packet.variant());
                    case WRAITH_KUNAI -> KunaiHands.demo(client.player, action, packet.variant());
                    case PRISM_KUNAI -> PrismHands.demo(client.player, action, packet.variant());
                    case GREATSWORD -> GreatswordHands.demo(client.player, action, packet.variant());
                    case RAIKIRI -> RaikiriHands.demo(client.player, action, packet.variant());
                    case SHADOW_HOOK -> ShadowHookHands.demo(client.player, action, packet.variant());
                } });
            } else if (weapon == HeroActionCatalog.Weapon.WRAITH_KUNAI) {
                var actor = client.level.getPlayerByUUID(packet.playerId());
                if (actor != null) KunaiRemoteActions.demonstrate(actor, action, packet.variant(), packet.startTick());
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> useWorld(null));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            useWorld(client.level);
            if (world == null) return;
            long now = world.getGameTime();
            for (Iterator<Map.Entry<UUID, Playback>> it = ACTIONS.entrySet().iterator(); it.hasNext();) {
                Map.Entry<UUID, Playback> entry = it.next();
                Playback playback = entry.getValue();
                var player = world.getPlayerByUUID(entry.getKey());
                if ((now - playback.startTick()) * .05f >= playback.duration()
                        || player != null && (!player.isAlive() || player.isSpectator()
                        || !playback.weapon().matches(player.getMainHandItem()))) it.remove();
            }
        });
    }

    public static void extract(Avatar avatar, AvatarRenderState state, float partial) {
        var renderState = (FabricRenderState) (Object) state;
        Frame frame = avatar instanceof Player player && player.isAlive() && !player.isSpectator()
                && SupplyReserveClient.view(player, partial) == null
                ? frame(player, partial) : null;
        renderState.setData(FRAME, frame);
    }

    public static void poseArms(HumanoidModel<?> model, AvatarRenderState state) {
        Frame frame = ((FabricRenderState) (Object) state).getData(FRAME);
        if (frame == null || frame.weapon() == HeroActionCatalog.Weapon.WRAITH_KUNAI) return;
        float handSign = state.mainArm == HumanoidArm.RIGHT ? 1f : -1f;
        float[] main = offsets(frame, false);
        apply(model.getArm(state.mainArm), main[0], main[1] * handSign, main[2] * handSign);
        float supportWeight = frame.weapon().dual() ? 1f : .28f;
        float[] support = offsets(frame, true);
        apply(model.getArm(state.mainArm.getOpposite()), support[0] * supportWeight,
                support[1] * -handSign * supportWeight, support[2] * -handSign * supportWeight);
    }

    private static Frame frame(Player player, float partial) {
        var active = activeAction(player, partial);
        if (active == null) return null;
        float progress = Math.clamp(active.time() / active.duration(), 0f, 1f);
        float contact = HeirloomCombat.contact(active.weapon(), active.action(), active.variant());
        if (contact > 0) {
            float at = Math.clamp(contact / active.duration(), .01f, .99f);
            progress = progress <= at ? progress / at * .48f : .48f + (progress - at) / (1 - at) * .52f;
        }
        return new Frame(active.weapon(), active.action(), active.variant(), progress);
    }

    public static ActiveAction activeAction(Player player, float partial) {
        if (!(player.level() instanceof ClientLevel level)) return null;
        if (player instanceof net.minecraft.client.player.LocalPlayer local) partial = HeirloomClock.partial(local, partial);
        useWorld(level);
        Playback playback = ACTIONS.get(player.getUUID());
        if (playback == null) return null;
        if (!playback.weapon().matches(player.getMainHandItem())) {
            ACTIONS.remove(player.getUUID());
            return null;
        }
        float age = Math.max(0, (level.getGameTime() - playback.startTick() + partial) * .05f);
        if (age >= playback.duration()) {
            ACTIONS.remove(player.getUUID());
            return null;
        }
        return new ActiveAction(playback.weapon(), playback.action(), playback.variant(), age, playback.duration());
    }

    private static float duration(HeroActionCatalog.Weapon weapon, HeroActionCatalog.Action action, int variant) {
        return switch (weapon) {
            case DUET -> DuetClient.demoDuration(action, variant);
            case FOX_BLADES -> FoxBladeHands.demoDuration(action, variant);
            case GRAND_SLAM -> GrandSlamHands.demoDuration(action, variant);
            case BUTTERFLY_KNIFE -> OctanePov.demoDuration(action, variant);
            case DORSAL_DAGGER -> DorsalDaggerHands.demoDuration(action, variant);
            case RAPTOR_CLAW -> RaptorClawHands.demoDuration(action, variant);
            case SERPENT_STING -> SerpentStingHands.demoDuration(action, variant);
            case WRAITH_KUNAI -> KunaiHands.demoDuration(action, variant);
            case PRISM_KUNAI -> PrismMotion.action(action,variant).duration();
            case GREATSWORD -> GreatswordMotion.action(action,variant).duration();
            case RAIKIRI -> RaikiriMotion.action(action,variant).duration();
            case SHADOW_HOOK -> ShadowHookMotion.action(action,variant).duration();
        } + .15f;
    }

    private static float[] offsets(Frame frame, boolean support) {
        float direction = (frame.variant() & 1) == 0 ? 1f : -1f;
        float[][] keys = switch (frame.action()) {
            case FIRST_DRAW, DRAW -> support
                    ? new float[][] {{0,0,0,0},{.22f,-.16f,.02f,-.05f},{.62f,-.42f,.04f,-.08f},{1,0,0,0}}
                    : new float[][] {{0,0,0,0},{.20f,-.46f,.08f,-.14f},{.62f,-1.02f,.10f,.10f},{1,-.05f,0,0}};
            case INSPECT, SPECIAL -> support
                    ? new float[][] {{0,0,0,0},{.18f,-.18f,.02f,-.04f},{.46f,-.52f,.03f,-.10f},{.78f,-.34f,0,-.04f},{1,0,0,0}}
                    : new float[][] {{0,0,0,0},{.16f,-.42f,.10f,-.12f},{.44f,-1.12f,.24f,-.24f},{.76f,-.88f,.20f,-.12f},{1,0,0,0}};
            case ATTACK, HEAVY -> support
                    ? new float[][] {{0,0,0,0},{.25f,-.16f,0,-.04f},{.55f,-.40f,-.05f,.05f},{1,0,0,0}}
                    : new float[][] {{0,0,0,0},{.20f,-1.12f,-.16f,.18f},{.48f,.76f,.24f,-.28f},{.74f,.22f,.08f,-.10f},{1,0,0,0}};
            case SPIN -> support
                    ? new float[][] {{0,0,0,0},{.25f,-.18f,.08f,-.04f},{.50f,-.24f,-.08f,.05f},{.75f,-.18f,.08f,-.04f},{1,0,0,0}}
                    : new float[][] {{0,-.28f,0,0},{.25f,-.54f,.34f,.22f},{.50f,-.34f,-.34f,-.22f},{.75f,-.16f,.34f,.22f},{1,-.28f,0,0}};
            case SHEATHE -> support
                    ? new float[][] {{0,0,0,0},{.32f,.10f,.02f,.04f},{.68f,-.18f,0,-.04f},{1,0,0,0}}
                    : new float[][] {{0,0,0,0},{.30f,.55f,.08f,.12f},{.66f,.36f,-.08f,-.10f},{1,0,0,0}};
            case KICK -> support
                    ? new float[][] {{0,0,0,0},{.30f,-.28f,-.12f,-.12f},{.60f,-.62f,-.08f,-.20f},{1,0,0,0}}
                    : new float[][] {{0,0,0,0},{.24f,-.76f,.14f,.30f},{.56f,-.44f,.12f,.46f},{1,0,0,0}};
        };
        float[] value = sample(frame.progress(), keys);
        if (frame.action() == HeroActionCatalog.Action.ATTACK || frame.action() == HeroActionCatalog.Action.SPIN) {
            value[1] *= direction;
            value[2] *= direction;
        } else if (!support && frame.action() == HeroActionCatalog.Action.INSPECT) {
            value[1] += direction * ((frame.variant() % 5) - 2) * .035f;
        }
        return value;
    }

    private static float[] sample(float t, float[][] keys) {
        int next = 1;
        while (next < keys.length - 1 && t > keys[next][0]) next++;
        float[] a = keys[next - 1], b = keys[next];
        float local = Math.clamp((t - a[0]) / (b[0] - a[0]), 0f, 1f);
        local = local * local * (3f - 2f * local);
        return new float[] {lerp(a[1], b[1], local), lerp(a[2], b[2], local), lerp(a[3], b[3], local)};
    }

    private static void apply(ModelPart arm, float x, float y, float z) {
        arm.xRot += x;
        arm.yRot += y;
        arm.zRot += z;
    }

    private static float lerp(float from, float to, float t) { return from + (to - from) * t; }

    private static void useWorld(ClientLevel level) {
        if (world != level) {
            world = level;
            ACTIONS.clear();
        }
    }

    private HeroDemoActionClient() {}
}
