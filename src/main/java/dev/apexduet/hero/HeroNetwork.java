package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

public final class HeroNetwork {
    public static final int SELECT=1, CLEAR=2, DRILL=3, BALL=4, GUNRUNNING=5, FIRE_BALL=6, BIG_DRILL=7, DRILLSLINGER=8;
    public static final int SELECT_VANTAGE=9, SELECT_OCTANE=10, STIM=11, JUMP_PAD=12, PAD_AIR_JUMP=13;
    public static final int OPEN=1, MARK=2, CAST_DRILL=3, CAST_BALL=4, SELECTED=5, UPGRADE_READY=6,
            CAST_STIM=7, CAST_PAD=8, CAST_TACTICAL=9, CAST_SUPER=10, PAD_FLIGHT=12, PAD_FLIGHT_REMAINING=13,
            DUET_KILL=14, DUET_INSPECT=15;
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
    public record VantageAim(boolean spot,float pitch,float yaw) implements CustomPacketPayload {
        public static final Type<VantageAim> TYPE=new Type<>(Duet.id("vantage_aim"));
        static final StreamCodec<ByteBuf,VantageAim> CODEC=StreamCodec.composite(ByteBufCodecs.BOOL,VantageAim::spot,
                ByteBufCodecs.FLOAT,VantageAim::pitch,ByteBufCodecs.FLOAT,VantageAim::yaw,VantageAim::new);
        @Override public Type<VantageAim> type() { return TYPE; }
    }
    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE,Action.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DrillAim.TYPE,DrillAim.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VantageAim.TYPE,VantageAim.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Signal.TYPE,Signal.CODEC);
        FoxCombatEffects.init();
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((victim,damage)->{
            if(damage.getDirectEntity() instanceof ServerPlayer killer && killer.getMainHandItem().is(Duet.BLADES)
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
    private HeroNetwork() {}
}
