package dev.apexduet.client;

import dev.apexduet.hero.SupplyItem.Kind;
import dev.apexduet.hero.SupplyNet;
import dev.apexduet.hero.SupplyReserve;
import java.math.BigInteger;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

public final class SupplyReserveClient {
    record UseView(Kind kind, InteractionHand hand, float ticks) {}
    private static boolean initialized;
    private static int nextTicket, pendingTicket, requestedAt;
    private static Player pendingPlayer;

    public static void init() {
        if (initialized) return;
        initialized = true;
        SupplyAudio.init();
        ClientPlayNetworking.registerGlobalReceiver(SupplyNet.Rejected.TYPE, (reply, ctx) -> {
            if (reply.ticket() == pendingTicket && ctx.player() == pendingPlayer) pendingPlayer = null;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> pendingPlayer = null);
    }

    public static BigInteger count(Kind kind) {
        return SupplyReserve.count(Minecraft.getInstance().player, kind);
    }

    public static boolean active() {
        var player = Minecraft.getInstance().player;
        if (SupplyReserve.active(player) != null) {
            pendingPlayer = null;
            return true;
        }
        if (player != null && pendingPlayer == player && player.tickCount - requestedAt < 40) return true;
        pendingPlayer = null;
        return false;
    }

    public static void select(Kind kind) {
        int ticket = ++nextTicket;
        if (kind != null && send(SupplyNet.USE, kind.ordinal(), ticket)) {
            pendingTicket = ticket;
            pendingPlayer = Minecraft.getInstance().player;
            requestedAt = pendingPlayer.tickCount;
            DuetClient.stopInspect();
        }
    }

    public static void cancel() {
        pendingPlayer = null;
        send(SupplyNet.CANCEL, 0, 0);
    }

    static UseView view(Player player, float partial) {
        if (player == null || !player.isAlive() || player.isSpectator()) return null;
        var use = SupplyReserve.active(player);
        return use == null ? null : new UseView(use.kind(), InteractionHand.MAIN_HAND,
                use.elapsed(player.level().getGameTime(), partial));
    }

    private static boolean send(int action, int kind, int ticket) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || !ClientPlayNetworking.canSend(SupplyNet.Request.TYPE)) return false;
        ClientPlayNetworking.send(new SupplyNet.Request(action, kind, ticket));
        return true;
    }

    private SupplyReserveClient() {}
}
