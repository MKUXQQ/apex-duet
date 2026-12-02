package dev.apexduet.hero;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

public final class SupplyItem extends Item {
    public static final int STACK_LIMIT = 64;
    public enum Kind {
        SHIELD_CELL("shield_cell", 50, true, false),
        SHIELD_BATTERY("shield_battery", 100, true, true),
        SYRINGE("syringe", 80, false, false),
        MED_KIT("med_kit", 160, false, true);

        public final String path;
        public final int ticks;
        public final boolean shield, full;
        Kind(String path, int ticks, boolean shield, boolean full) {
            this.path = path;
            this.ticks = ticks;
            this.shield = shield;
            this.full = full;
        }
        private static final Kind[] BY_ID = values();
        static Kind byId(int id) { return id >= 0 && id < BY_ID.length ? BY_ID[id] : null; }
        static Kind requireId(int id) {
            var kind = byId(id);
            if (kind == null) throw new IllegalArgumentException("Unknown healing supply id: " + id);
            return kind;
        }
        Component label() { return Component.translatable("item.apexduet." + path); }
    }

    public final Kind kind;

    SupplyItem(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
    }

    public static boolean needed(Player player, Kind kind) {
        if (!player.isAlive() || player.isSpectator()) return false;
        if (!kind.shield) return player.getHealth() < player.getMaxHealth();
        var state = Heroes.state(player);
        return state.active() && state.shield() < state.capacity();
    }

    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    static boolean restore(ServerPlayer player, Kind kind) {
        if (!needed(player, kind)) return false;
        if (kind.shield) return Heroes.recharge(player, kind.full ? Heroes.state(player).capacity() : 5);
        float before = player.getHealth();
        player.heal(kind.full ? player.getMaxHealth() : 5f);
        return player.getHealth() > before;
    }

}
