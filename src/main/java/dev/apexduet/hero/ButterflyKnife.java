package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.minecraft.world.entity.player.Player;

public final class ButterflyKnife {
    public static boolean held(Player player) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.isSleeping()
                || player.isUsingItem() || SupplyReserve.active(player) != null) return false;
        var stack = player.getMainHandItem();
        if (stack.is(Duet.BUTTERFLY_KNIFE)) return true;
        return (stack.isEmpty() || stack.is(HeroItems.TERMINAL))
                && (Heroes.octaneVisual(player) || Heroes.state(player).octane());
    }

    private ButterflyKnife() {}
}
