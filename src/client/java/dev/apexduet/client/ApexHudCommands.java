package dev.apexduet.client;

import dev.apexduet.hero.HudConfigMessage;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

public final class ApexHudCommands {
    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(HudConfigMessage.TYPE, (msg, context) -> {
            var player = context.player();
            if (player == null || player != context.client().player) return;
            ApexHudLayout layout = ApexHudLayout.current();
            switch (msg.action()) {
                case HudConfigMessage.SHOW -> {}
                case HudConfigMessage.SCALE -> layout = new ApexHudLayout(msg.scale(), layout.x(), layout.y());
                case HudConfigMessage.POS -> layout = new ApexHudLayout(layout.scale(), msg.x(), msg.y());
                case HudConfigMessage.RESET -> layout = ApexHudLayout.DEFAULT;
                default -> { return; }
            }
            if (msg.action() != HudConfigMessage.SHOW && !layout.apply())
                player.sendSystemMessage(Component.translatable("command.apexduet.hud.save_failed"));
            player.sendSystemMessage(Component.translatable("command.apexduet.hud.status",
                    Float.toString(layout.scale()), layout.x(), layout.y()));
        });
    }

    private ApexHudCommands() {}
}
