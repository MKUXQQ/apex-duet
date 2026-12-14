package dev.apexduet.hero;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.HeroActionCatalog.Weapon;

/** The server owns the contact clock; packets select an existing animation, never damage or delay. */
public final class HeirloomCombat {
    private record Strike(Weapon weapon, ItemStack stack, int slot, Entity target, long contact) {}
    private static final Map<ServerPlayer, Strike> PENDING = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST = new WeakHashMap<>();
    private static Player resolving;

    // Seconds on the actual rendered tracks, rounded up to a server tick at scheduling time.
    // Native tracks without hit notifications use their forward contact pose; these are
    // presentation registrations, not invented source-game animation events.
    private static final float[][] CONTACT = {
        {10/24f*1.12f,10/25f*1.21f,10/25f*1.15f,11/25f*1.24f,11/25f*1.11f,
                11/24f*1.17f,10/24f*1.06f,9/24f*1.17f,10/24f*1.13f,.5f*1.07f},
        {6/30f,8/30f,8/30f},
        {12/30f,10/30f,11/30f,14/30f,12/30f,10/30f,12/30f,5/30f,11/30f,11/30f,11/30f,12/30f},
        {.333334f},
        {11/30f,10/30f,12/30f,12/30f,12/30f,11/30f,10/30f,11/30f,12/30f},
        {10/30f,10/30f,9/30f,9/30f,10/30f,11/30f,11/30f,11/30f,10/30f,10/30f,10/30f,10/30f},
        {8/30f,9/30f,10/30f,8/30f,11/30f,8/30f,10/30f,8/30f,10/30f,9/30f,12/30f},
        {9/30f,9/30f,11/30f,14/30f,14/30f,11/30f,14/30f,12/30f},
        {7/30f,8/30f},
        {.30f,.35f,.35f,.30f,.30f,.35f,.40f,.45f,.35f,.35f},
        {6/30f,7/30f,9/30f},
        {5/30f,6/30f,6/30f}
    };

    public static boolean defer(Player player) {
        return player != resolving && HeirloomDamage.wielded(player);
    }

    public static boolean wielding(Player player, Weapon weapon) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isSleeping()
                && !player.isUsingItem() && SupplyReserve.active(player) == null
                && (weapon == Weapon.BUTTERFLY_KNIFE ? ButterflyKnife.held(player)
                        : weapon.matches(player.getMainHandItem()));
    }

    public static float contact(Weapon weapon, Action action, int variant) {
        if (!HeroActionCatalog.validVariant(weapon, action, variant)) return 0;
        if (action == Action.HEAVY) return switch (weapon) {
            case FOX_BLADES -> 8/30f;
            case PRISM_KUNAI -> 8/30f;
            case RAIKIRI -> 11/30f;
            case SHADOW_HOOK -> 4/30f;
            default -> 0;
        };
        return action == Action.ATTACK ? CONTACT[weapon.ordinal()][variant] : 0;
    }

    public static void intent(ServerPlayer player, HeroNetwork.MeleeIntent packet) {
        if (packet.actionId().equals("cancel")) { PENDING.remove(player); return; }
        Weapon weapon = Weapon.byId(packet.weaponId());
        Action action = Action.byId(packet.actionId());
        if (weapon == null || action == null || !player.isAlive() || player.isSpectator()
                || !wielding(player, weapon)) return;
        float contact = contact(weapon, action, packet.variant());
        if (contact <= 0) return;
        long now = player.level().getGameTime();
        if (now - LAST.getOrDefault(player, Long.MIN_VALUE / 2) < (weapon == Weapon.FOX_BLADES ? 10 : 4)) return;
        int lead = Math.clamp(packet.startLead(), 0, 1);
        Entity target = packet.targetId() < 0 ? null : player.level().getEntity(packet.targetId());
        if (target == player) target = null;
        LAST.put(player, now);
        PENDING.put(player, new Strike(weapon, player.getMainHandItem(), player.getInventory().getSelectedSlot(),
                target, now + lead + (int)Math.ceil(contact * 20 - .00001f)));
        // Kunai already broadcasts its complete original rig through KunaiNetwork.
        if (weapon != Weapon.WRAITH_KUNAI) HeroNetwork.meleeAction(player, weapon, action, packet.variant(), now + lead);
    }

    public static void tick() {
        var it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            ServerPlayer player = entry.getKey();
            Strike strike = entry.getValue();
            if (!player.isAlive() || player.isSpectator() || player.hasDisconnected()
                    || !wielding(player, strike.weapon())
                    || strike.stack() != player.getMainHandItem()
                    || strike.slot() != player.getInventory().getSelectedSlot()) { it.remove(); continue; }
            if (player.level().getGameTime() < strike.contact()) continue;
            it.remove();
            Entity target = strike.target();
            if (target == null || !target.isAlive() || target.level() != player.level()
                    || !player.isWithinAttackRange(strike.stack(), target.getBoundingBox(), 0)
                    || !player.hasLineOfSight(target)) continue;
            resolving = player;
            try { player.attack(target); } finally { resolving = null; }
        }
    }

    private HeirloomCombat() {}
}
