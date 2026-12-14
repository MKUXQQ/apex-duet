package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import dev.apexduet.hero.HeroNetwork;
import dev.apexduet.hero.HeirloomCombat;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;

/** Called once when a real attack clip starts, including a buffered attack after a draw. */
public final class HeirloomCombatClient {
    private static int demonstration;
    private static LocalPlayer actor;
    private static ItemStack stack;
    private static Weapon heldWeapon;
    private static int slot;
    public static void demonstration(Runnable action) {
        cancel();
        ++demonstration;
        try { action.run(); } finally { --demonstration; }
    }
    public static void begin(LocalPlayer player, Weapon weapon, Action action, int variant, int startTick, float offset) {
        if (demonstration != 0 || !HeirloomCombat.wielding(player, weapon)
                || !ClientPlayNetworking.canSend(HeroNetwork.MeleeIntent.TYPE)) return;
        var mc = Minecraft.getInstance();
        int target = mc.hitResult instanceof EntityHitResult hit ? hit.getEntity().getId() : -1;
        actor = player; stack = player.getMainHandItem(); heldWeapon = weapon; slot = player.getInventory().getSelectedSlot();
        ClientPlayNetworking.send(new HeroNetwork.MeleeIntent(weapon.id(), action.id(), variant, target,
                Math.clamp(startTick - player.tickCount, 0, 1)));
    }
    public static void cancel() {
        if (actor == null) return;
        actor = null; stack = null; heldWeapon = null;
        if (ClientPlayNetworking.canSend(HeroNetwork.MeleeIntent.TYPE))
            ClientPlayNetworking.send(new HeroNetwork.MeleeIntent("", "cancel", 0, -1, 0));
    }
    public static void cancel(LocalPlayer player, Weapon weapon) {
        if (demonstration == 0 && actor == player && heldWeapon == weapon) cancel();
    }
    public static void tick(Minecraft mc) {
        if (actor != null && (mc.player != actor || !HeirloomCombat.wielding(actor, heldWeapon)
                || actor.getMainHandItem() != stack || actor.getInventory().getSelectedSlot() != slot)) cancel();
    }
    private HeirloomCombatClient() {}
}
