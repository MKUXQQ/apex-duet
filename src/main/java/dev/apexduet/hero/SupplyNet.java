package dev.apexduet.hero;

import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyItem.Kind;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public final class SupplyNet {
    public static final int USE = 0, CANCEL = 1;
    public record Request(int action, int kind, int ticket) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Duet.id("supply_request"));
        static final StreamCodec<ByteBuf, Request> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Request::action, ByteBufCodecs.VAR_INT, Request::kind,
                ByteBufCodecs.VAR_INT, Request::ticket, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }
    public record Rejected(int ticket) implements CustomPacketPayload {
        public static final Type<Rejected> TYPE = new Type<>(Duet.id("supply_refused"));
        static final StreamCodec<ByteBuf, Rejected> STREAM = ByteBufCodecs.VAR_INT.map(Rejected::new, Rejected::ticket);
        @Override public Type<Rejected> type() { return TYPE; }
    }

    static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.STREAM);
        PayloadTypeRegistry.clientboundPlay().register(Rejected.TYPE, Rejected.STREAM);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (request, context) -> {
            var player = context.player();
            if (request.action == CANCEL) {
                SupplyReserve.cancel(player);
                return;
            }
            if (request.action != USE) return;
            Kind kind = Kind.byId(request.kind);
            if ((kind == null || !SupplyReserve.start(player, kind)) && ServerPlayNetworking.canSend(player, Rejected.TYPE))
                ServerPlayNetworking.send(player, new Rejected(request.ticket));
        });
    }

    private SupplyNet() {}
}
