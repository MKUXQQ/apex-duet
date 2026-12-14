package dev.apexduet.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** All views of the held rig sample one monotonic interval, including paused inventory renders. */
final class HeirloomClock {
    private static LocalPlayer owner;
    private static int tick;
    private static float last;
    static float partial(LocalPlayer player, float partial) {
        if (owner != player) { owner = player; tick = player.tickCount; last = 0; }
        var mc = Minecraft.getInstance();
        boolean paused = mc.isPaused();
        if (tick != player.tickCount) { tick = player.tickCount; last = paused ? last : 0; }
        // Inventory avatars pass fixed 0/1 values; sample the real render interval instead.
        if (!paused) last = Math.max(last, Math.clamp(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), 0f, 1f));
        return last;
    }
    private HeirloomClock() {}
}
