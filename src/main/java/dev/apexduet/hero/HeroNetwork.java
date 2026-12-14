package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import java.util.Map;
import java.util.WeakHashMap;

public final class HeroNetwork {
    private static final Map<ServerPlayer, DemoAction> DEMOS = new WeakHashMap<>();
    public static final int SELECT=1, CLEAR=2, DRILL=3, BALL=4, GUNRUNNING=5, FIRE_BALL=6, BIG_DRILL=7, DRILLSLINGER=8;
    public static final int SELECT_VANTAGE=9, SELECT_OCTANE=10, STIM=11, JUMP_PAD=12, PAD_AIR_JUMP=13;
    public static final int SELECT_PATHFINDER=14;
    public static final int PATHFINDER_GRAPPLE=15, PATHFINDER_ZIPLINE=16,
            PATHFINDER_SUPER_GRAPPLE=18, PATHFINDER_ZIPLINE_GRAB=19;
    public static final int OPEN=1, MARK=2, CAST_DRILL=3, CAST_BALL=4, SELECTED=5, UPGRADE_READY=6,
            CAST_STIM=7, CAST_PAD=8, CAST_TACTICAL=9, CAST_SUPER=10, PAD_FLIGHT=12, PAD_FLIGHT_REMAINING=13,
            DUET_KILL=14, DUET_INSPECT=15, CAST_PATHFINDER_GRAPPLE=16, CAST_PATHFINDER_ZIPLINE=17,
            PATHFINDER_ZIPLINE_RIDE_START=20, PATHFINDER_ZIPLINE_RIDE_STOP=21;
    public record Action(int code) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(Duet.id("hero_input"));
        public static final StreamCodec<ByteBuf,Action> CODEC=ByteBufCodecs.VAR_INT.map(Action::new,Action::code);
        @Override public Type<Action> type() { return TYPE; }
    }
    public record DrillAim(float pitch, float yaw) implements CustomPacketPayload {
        public static final Type<DrillAim> TYPE = new Type<>(Duet.id("drill_aim"));
        static final StreamCodec<ByteBuf, DrillAim> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, DrillAim::pitch,
                ByteBufCodecs.FLOAT, DrillAim::yaw, DrillAim::new);
        @Override public Type<DrillAim> type() { return TYPE; }
    }
    public record Signal(int code,int arg) implements CustomPacketPayload {
        public static final Type<Signal> TYPE=new Type<>(Duet.id("hero_event"));
        public static final StreamCodec<ByteBuf,Signal> CODEC=StreamCodec.composite(ByteBufCodecs.VAR_INT,Signal::code,ByteBufCodecs.VAR_INT,Signal::arg,Signal::new);
        @Override public Type<Signal> type() { return TYPE; }
    }
    public record DemoAction(Identifier dimension, UUID playerId, String weaponId, String actionId, int variant, long startTick)
            implements CustomPacketPayload {
        public static final Type<DemoAction> TYPE = new Type<>(Duet.id("hero_demo_action"));
        public static final StreamCodec<ByteBuf, DemoAction> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, DemoAction::dimension,
                UUIDUtil.STREAM_CODEC, DemoAction::playerId,
                ByteBufCodecs.STRING_UTF8, DemoAction::weaponId,
                ByteBufCodecs.STRING_UTF8, DemoAction::actionId,
                ByteBufCodecs.VAR_INT, DemoAction::variant,
                ByteBufCodecs.VAR_LONG, DemoAction::startTick, DemoAction::new);
        @Override public Type<DemoAction> type() { return TYPE; }
    }
    public record VantageAim(boolean spot,float pitch,float yaw) implements CustomPacketPayload {
        public static final Type<VantageAim> TYPE=new Type<>(Duet.id("vantage_aim"));
        static final StreamCodec<ByteBuf,VantageAim> CODEC=StreamCodec.composite(ByteBufCodecs.BOOL,VantageAim::spot,
                ByteBufCodecs.FLOAT,VantageAim::pitch,ByteBufCodecs.FLOAT,VantageAim::yaw,VantageAim::new);
        @Override public Type<VantageAim> type() { return TYPE; }
    }
    public record MeleeIntent(String weaponId, String actionId, int variant, int targetId, int startLead)
            implements CustomPacketPayload {
        public static final Type<MeleeIntent> TYPE = new Type<>(Duet.id("heirloom_melee"));
        public static final StreamCodec<ByteBuf, MeleeIntent> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, MeleeIntent::weaponId, ByteBufCodecs.STRING_UTF8, MeleeIntent::actionId,
                ByteBufCodecs.VAR_INT, MeleeIntent::variant, ByteBufCodecs.VAR_INT, MeleeIntent::targetId,
                ByteBufCodecs.VAR_INT, MeleeIntent::startLead, MeleeIntent::new);
        @Override public Type<MeleeIntent> type() { return TYPE; }
    }
    public static void init() {
        HeirloomPoseNetwork.init();
        PayloadTypeRegistry.serverboundPlay().register(MeleeIntent.TYPE, MeleeIntent.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(MeleeIntent.TYPE, (packet, context) -> HeirloomCombat.intent(context.player(), packet));
        ServerTickEvents.END_SERVER_TICK.register(server -> HeirloomCombat.tick());
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE,Action.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DrillAim.TYPE,DrillAim.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VantageAim.TYPE,VantageAim.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Signal.TYPE,Signal.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(DemoAction.TYPE, DemoAction.CODEC);
        EntityTrackingEvents.START_TRACKING.register((entity, viewer) -> {
            if (entity instanceof ServerPlayer actor) {
                DemoAction packet = DEMOS.get(actor);
                if (packet != null && currentDemo(actor, packet)
                        && packet.dimension().equals(viewer.level().dimension().identifier())
                        && ServerPlayNetworking.canSend(viewer, DemoAction.TYPE))
                    ServerPlayNetworking.send(viewer, packet);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server ->
                DEMOS.entrySet().removeIf(entry -> !currentDemo(entry.getKey(), entry.getValue())));
        FoxCombatEffects.init();
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((victim,damage)->{
            if(damage.getDirectEntity() instanceof ServerPlayer killer
                    && (killer.getMainHandItem().is(Duet.BLADES) || killer.getMainHandItem().is(Duet.RAPTOR_CLAW)
                    || killer.getMainHandItem().is(Duet.SERPENT_STING))
                    && damage.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK))
                tell(killer,DUET_KILL,0);
            FoxCombatEffects.killed(victim,damage);
        });
        PayloadTypeRegistry.clientboundPlay().register(HudConfigMessage.TYPE,HudConfigMessage.STREAM);
        ServerPlayNetworking.registerGlobalReceiver(Action.TYPE,(packet,ctx)->Heroes.input(ctx.player(),packet.code()));
        ServerPlayNetworking.registerGlobalReceiver(DrillAim.TYPE,(packet,ctx)->Heroes.castDrill(ctx.player(),packet.pitch(),packet.yaw()));
        ServerPlayNetworking.registerGlobalReceiver(VantageAim.TYPE,(packet,ctx)->{
            if (packet.spot()) VantageAbilities.spot(ctx.player(),packet.pitch(),packet.yaw());
            else VantageAbilities.fire(ctx.player(),packet.pitch(),packet.yaw());
        });
    }
    public static void tell(ServerPlayer player,int code,int arg) {
        if (ServerPlayNetworking.canSend(player,Signal.TYPE)) ServerPlayNetworking.send(player,new Signal(code,arg));
    }
    public static void demoAction(ServerPlayer player, HeroActionCatalog.Weapon weapon,
                                  HeroActionCatalog.Action action, int variant) {
        var level = (ServerLevel) player.level();
        if (!HeroActionCatalog.validVariant(weapon, action, variant) || !weapon.matches(player.getMainHandItem())) return;
        var packet = new DemoAction(level.dimension().identifier(), player.getUUID(), weapon.id(), action.id(), variant, level.getGameTime());
        DEMOS.put(player, packet);
        for (ServerPlayer viewer : level.players()) {
            if (ServerPlayNetworking.canSend(viewer, DemoAction.TYPE)) ServerPlayNetworking.send(viewer, packet);
        }
    }
    public static void meleeAction(ServerPlayer player, HeroActionCatalog.Weapon weapon,
                                   HeroActionCatalog.Action action, int variant, long startTick) {
        var level = (ServerLevel) player.level();
        var packet = new DemoAction(level.dimension().identifier(), player.getUUID(), weapon.id(), action.id(), variant, startTick);
        for (ServerPlayer viewer : level.players())
            if (viewer != player && ServerPlayNetworking.canSend(viewer, DemoAction.TYPE))
                ServerPlayNetworking.send(viewer, packet);
    }
    private static boolean currentDemo(ServerPlayer player, DemoAction packet) {
        var weapon = HeroActionCatalog.Weapon.byId(packet.weaponId());
        return player.isAlive() && !player.isSpectator() && weapon != null
                && weapon.matches(player.getMainHandItem())
                && packet.dimension().equals(player.level().dimension().identifier())
                && player.level().getGameTime() - packet.startTick() < 1200;
    }
    private HeroNetwork() {}
}
