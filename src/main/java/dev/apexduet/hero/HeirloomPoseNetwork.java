package dev.apexduet.hero;

import dev.apexduet.Duet;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import io.netty.buffer.ByteBuf;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** The sender owns its pose; the server checks its held heirloom before publishing it. */
public final class HeirloomPoseNetwork {
    public static final float MAX_OFFSET = Integer.MAX_VALUE * .05f;
    private record Active(Packet packet, ItemStack stack, int slot) {}
    private static final Map<ServerPlayer, Active> ACTIVE = new WeakHashMap<>();
    private static final Set<String> DUET = Set.of("REST","LOOK","TRIAL","TOAST","SUSHI_FRONT",
            "INSPECT_SPIN","SPRINT_SPIN","PALM_SPIN","CROSS_PASS","HIGH_CATCH","DUET_RETAIL_INSPECT","DRAW","STRIKE");
    private static final Set<String> FOX = Set.of("IDLE","DRAW","INSPECT","SLASH_RIGHT","SLASH_LEFT",
            "HEAVY","COMBO_FINISH","SHEATHE","REDRAW");
    private static final Set<String> RAPTOR = Set.of("idle_01","idle_02","idle_air","idle_airsprint","sprintslide","crouch","sprint",
            "idle_to_sprint","idle_to_crouch","sprint_to_idle","crouch_to_idle",
            "drawfirst","draw","draw_sharp","draw_spin","draw_open_spin","draw_fingerspin","draw_backhand_spin",
            "draw_brspinflick","draw_allan","draw_sprinting","draw_sprinting_flick","draw_sprinting_flickforward",
            "draw_sprint_toss","drawsprint_thumbswitch","draw_airsprint","inspect_generic","inspect_cellspin",
            "inspect_brepicspin","inspect_holo","inspect_oops","inspect_oopsSIKE","melee_idle","melee_idle_swipe",
            "melee_brinandout","melee_crouch_stab","melee_crouch_friendly","melee_jump","melee_jump_kick",
            "melee_door_stab","melee_jump_airsprint","melee_sliding","melee_sprinting","melee_sprinting02",
            "melee_fingergun","raptor_spin","holster","holster_sprinting");

    public record Request(String weapon, String clip, int variant, float offset) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Duet.id("heirloom_pose_request"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Request::weapon, ByteBufCodecs.STRING_UTF8, Request::clip,
                ByteBufCodecs.VAR_INT, Request::variant, ByteBufCodecs.FLOAT, Request::offset, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }
    public record Packet(Identifier dimension, UUID actor, String weapon, String clip, int variant, long tick, float offset)
            implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(Duet.id("heirloom_pose"));
        public static final StreamCodec<ByteBuf, Packet> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, Packet::dimension, UUIDUtil.STREAM_CODEC, Packet::actor,
                ByteBufCodecs.STRING_UTF8, Packet::weapon, ByteBufCodecs.STRING_UTF8, Packet::clip,
                ByteBufCodecs.VAR_INT, Packet::variant, ByteBufCodecs.VAR_LONG, Packet::tick,
                ByteBufCodecs.FLOAT, Packet::offset, Packet::new);
        @Override public Type<Packet> type() { return TYPE; }
    }
    public static boolean valid(Weapon weapon, String clip, int variant) {
        if (weapon == null || variant < 0) return false;
        return switch (weapon) {
            case DUET -> DUET.contains(clip) && variant < (clip.equals("DRAW") ? 9 : 10);
            case FOX_BLADES -> FOX.contains(clip) && variant == 0;
            case GRAND_SLAM -> switch (clip) {
                case "0" -> variant < 11; case "1" -> variant < 12;
                case "2" -> variant < 6; case "3" -> variant < 8; default -> false;
            };
            case BUTTERFLY_KNIFE -> Set.of("0","1","2","3","4","5").contains(clip) && variant < 2;
            case DORSAL_DAGGER, SERPENT_STING -> switch (clip) {
                case "IDLE", "SHEATHE" -> variant == 0; case "DRAW" -> variant < 9;
                case "INSPECT" -> variant < (weapon == Weapon.DORSAL_DAGGER ? 3 : 4);
                case "SPIN" -> variant < 2;
                case "ATTACK" -> variant < (weapon == Weapon.DORSAL_DAGGER ? 9 : 11); default -> false;
            };
            case RAPTOR_CLAW -> RAPTOR.contains(clip) && variant == 0;
            case WRAITH_KUNAI -> false; // KunaiNetwork carries the original-rig spin release events.
            case GREATSWORD -> switch (clip) {
                case "IDLE", "SPRINT", "CROUCH", "FIRST_DRAW", "SPIN", "SHEATHE" -> variant == 0;
                case "DRAW" -> HeroActionCatalog.validVariant(weapon, Action.DRAW, variant);
                case "INSPECT" -> HeroActionCatalog.validVariant(weapon, Action.INSPECT, variant);
                case "ATTACK" -> HeroActionCatalog.validVariant(weapon, Action.ATTACK, variant);
                default -> false;
            };
            case PRISM_KUNAI -> switch (clip) {
                case "IDLE", "DRAW", "HEAVY", "SPIN", "SHEATHE", "CATCH" -> variant == 0;
                case "INSPECT" -> HeroActionCatalog.validVariant(weapon, Action.INSPECT, variant);
                case "ATTACK" -> HeroActionCatalog.validVariant(weapon, Action.ATTACK, variant);
                default -> false;
            };
            case RAIKIRI, SHADOW_HOOK -> switch (clip) {
                case "IDLE", "DRAW", "INSPECT", "HEAVY", "SPIN", "SHEATHE" -> variant == 0;
                case "ATTACK" -> HeroActionCatalog.validVariant(weapon, Action.ATTACK, variant);
                default -> false;
            };
        };
    }
    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE, Packet.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (request, context) -> {
            ServerPlayer actor = context.player();
            if (request.weapon.isEmpty()) { clear(actor); return; }
            Weapon weapon = Weapon.byId(request.weapon);
            if (!valid(weapon, request.clip, request.variant) || !HeirloomCombat.wielding(actor, weapon)
                    || !Float.isFinite(request.offset) || request.offset < 0 || request.offset > MAX_OFFSET) return;
            var packet = new Packet(actor.level().dimension().identifier(), actor.getUUID(), weapon.id(),
                    request.clip, request.variant, actor.level().getGameTime(), request.offset);
            ACTIVE.put(actor, new Active(packet, actor.getMainHandItem(), actor.getInventory().getSelectedSlot()));
            publish(actor, packet);
        });
        EntityTrackingEvents.START_TRACKING.register((entity, viewer) -> {
            if (entity instanceof ServerPlayer actor) {
                Active active = ACTIVE.get(actor);
                if (active != null && current(actor, active) && ServerPlayNetworking.canSend(viewer, Packet.TYPE))
                    ServerPlayNetworking.send(viewer, active.packet);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var iterator = ACTIVE.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (!current(entry.getKey(), entry.getValue())) {
                    iterator.remove(); publish(entry.getKey(), cleared(entry.getValue().packet));
                }
            }
        });
    }
    private static boolean current(ServerPlayer actor, Active active) {
        return !actor.isRemoved() && HeirloomCombat.wielding(actor, Weapon.byId(active.packet.weapon))
                && active.stack == actor.getMainHandItem() && active.slot == actor.getInventory().getSelectedSlot()
                && active.packet.dimension.equals(actor.level().dimension().identifier())
                && actor.level().getGameTime() - active.packet.tick < 1200;
    }
    private static void clear(ServerPlayer actor) {
        Active previous = ACTIVE.remove(actor);
        if (previous != null) publish(actor, cleared(previous.packet));
    }
    private static Packet cleared(Packet before) {
        return new Packet(before.dimension, before.actor, "", "", 0, before.tick, 0);
    }
    private static void publish(ServerPlayer actor, Packet packet) {
        for (ServerPlayer viewer : actor.level().getServer().getPlayerList().getPlayers())
            if (packet.dimension.equals(viewer.level().dimension().identifier()) && ServerPlayNetworking.canSend(viewer, Packet.TYPE))
                ServerPlayNetworking.send(viewer, packet);
    }
    private HeirloomPoseNetwork() {}
}
