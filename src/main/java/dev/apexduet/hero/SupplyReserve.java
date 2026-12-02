package dev.apexduet.hero;

import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyItem.Kind;
import io.netty.buffer.ByteBuf;
import java.math.BigInteger;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class SupplyReserve {
    private static final Kind[] KINDS = Kind.values();
    private static final BigInteger BATCH = BigInteger.valueOf(SupplyItem.STACK_LIMIT);
    public record Use(Kind kind, long startedAt) {
        private static final StreamCodec<ByteBuf, Use> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.map(Kind::requireId, Kind::ordinal), Use::kind,
                ByteBufCodecs.VAR_LONG, Use::startedAt, Use::new);

        public float elapsed(long gameTime, float partial) {
            return Math.clamp((float)(gameTime - startedAt) + partial, 0f, kind.ticks);
        }
    }
    private record Guard(ResourceKey<Level> dimension, int slot, ItemStack main, int mainCount, ItemStack off, int offCount) {
        Guard(ServerPlayer p) {
            this(p.level().dimension(), p.getInventory().getSelectedSlot(), p.getMainHandItem(), p.getMainHandItem().getCount(),
                    p.getOffhandItem(), p.getOffhandItem().getCount());
        }
        boolean stillHolding(ServerPlayer p) {
            return dimension.equals(p.level().dimension()) && slot == p.getInventory().getSelectedSlot()
                    && main == p.getMainHandItem() && off == p.getOffhandItem()
                    && main.getCount() >= mainCount && off.getCount() >= offCount;
        }
    }
    private static final AttachmentType<SupplyCounts> LEGACY = AttachmentRegistry.create(Duet.id("supply_reserve"),
            b -> b.persistent(SupplyCounts.CODEC).copyOnDeath());
    private static final AttachmentType<Use> USING = AttachmentRegistry.create(Duet.id("supply_use"),
            b -> b.syncWith(Use.STREAM, AttachmentSyncPredicate.all()));
    private static final AttachmentType<Guard> GUARD = AttachmentRegistry.create(Duet.id("supply_held_slot"));

    public static void init() {
        SupplyNet.init();
        ServerPlayerEvents.JOIN.register(SupplyReserve::deliverLegacy);
        ServerPlayerEvents.LEAVE.register(SupplyReserve::cancel);
        ServerPlayerEvents.ALLOW_DEATH.register((player, source, damage) -> {
            cancel(player);
            return true;
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old, next, alive) -> {
            cancel(next);
            deliverLegacy(next);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerList().getPlayers()) tick(player);
        });
        AttackBlockCallback.EVENT.register((p,l,h,pos,face) -> interrupt(p));
        AttackEntityCallback.EVENT.register((p,l,h,e,hit) -> interrupt(p));
        UseBlockCallback.EVENT.register((p,l,h,hit) -> interrupt(p));
        UseEntityCallback.EVENT.register((p,l,h,e,hit) -> interrupt(p));
        UseItemCallback.EVENT.register((p,l,h) -> interrupt(p));
    }

    public static Use active(Player player) {
        return player == null ? null : ((AttachmentTarget)player).getAttached(USING);
    }

    public static BigInteger count(Player player, Kind kind) {
        if (player == null || kind == null) return BigInteger.ZERO;
        var inventory = player.getInventory();
        var wanted = HeroItems.supplyItem(kind);
        long total = 0;
        for (var stack : inventory.getNonEquipmentItems())
            if (stack.is(wanted)) total += stack.getCount();
        var off = inventory.getItem(Inventory.SLOT_OFFHAND);
        if (off.is(wanted)) total += off.getCount();
        return BigInteger.valueOf(total);
    }

    private static int sourceSlot(Inventory inventory, Kind kind) {
        var wanted = HeroItems.supplyItem(kind);
        var items = inventory.getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) {
            if (items.get(slot).is(wanted)) return slot;
        }
        return inventory.getItem(Inventory.SLOT_OFFHAND).is(wanted) ? Inventory.SLOT_OFFHAND : -1;
    }

    private static void deliverLegacy(ServerPlayer player) {
        var owner = (AttachmentTarget)player;
        var original = owner.getAttached(LEGACY);
        if (original == null || !player.isAlive() || player.isSpectator()
                || player.containerMenu != player.inventoryMenu || active(player) != null) return;
        var pending = original;
        var inventory = player.getInventory();
        int first = Math.floorMod(player.level().getGameTime() / 20, KINDS.length);
        for (int i = 0; i < KINDS.length; i++) {
            Kind kind = KINDS[(first + i) % KINDS.length];
            int proposed = pending.get(kind).min(BATCH).intValue();
            if (proposed == 0) continue;
            int delivered = placeLegacy(inventory, kind, proposed);
            if (delivered > 0) pending = pending.delivered(kind, delivered);
        }
        // Both the real slots and their remaining legacy balance belong to the same player save.
        if (pending.empty()) owner.removeAttached(LEGACY);
        else if (pending != original) owner.setAttached(LEGACY, pending);
        if (pending != original) {
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
        }
    }

    private static int placeLegacy(Inventory inventory, Kind kind, int amount) {
        var sample = new ItemStack(HeroItems.supplyItem(kind));
        var items = inventory.getNonEquipmentItems();
        int left = amount;
        // Manual placement distinguishes real capacity from vanilla's creative overflow discard.
        for (int index = 0; index <= items.size() && left > 0; index++) {
            var stack = index == items.size() ? inventory.getItem(Inventory.SLOT_OFFHAND) : items.get(index);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(sample, stack)) continue;
            int add = Math.min(left, inventory.getMaxStackSize(stack) - stack.getCount());
            if (add > 0) {
                stack.grow(add);
                left -= add;
            }
        }
        for (int slot = 0; slot < items.size() && left > 0; slot++) {
            if (!items.get(slot).isEmpty()) continue;
            int add = Math.min(left, inventory.getMaxStackSize(sample));
            if (add > 0) {
                inventory.setItem(slot, sample.copyWithCount(add));
                left -= add;
            }
        }
        return amount - left;
    }

    static boolean start(ServerPlayer player, Kind kind) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || active(player) != null
                || player.isUsingItem() || player.containerMenu != player.inventoryMenu) return false;
        if (sourceSlot(player.getInventory(), kind) < 0) {
            player.sendOverlayMessage(Component.translatable("supply.apexduet.empty", kind.label()));
            return false;
        }
        if (!SupplyItem.needed(player, kind)) {
            player.sendOverlayMessage(Component.translatable("supply.apexduet.not_needed", kind.label()));
            return false;
        }
        var owner = (AttachmentTarget)player;
        owner.setAttached(GUARD, new Guard(player));
        owner.setAttached(USING, new Use(kind, player.level().getGameTime()));
        return true;
    }

    public static void cancel(ServerPlayer player) {
        var owner = (AttachmentTarget)player;
        if (owner.hasAttached(USING)) owner.removeAttached(USING);
        if (owner.hasAttached(GUARD)) owner.removeAttached(GUARD);
    }

    private static InteractionResult interrupt(Player player) {
        if (player instanceof ServerPlayer server && active(server) != null) {
            cancel(server);
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    private static void tick(ServerPlayer player) {
        if (player.tickCount % 20 == 0) deliverLegacy(player);
        Use use = active(player);
        if (use == null) return;
        var inventory = player.getInventory();
        int source = sourceSlot(inventory, use.kind);
        var guard = ((AttachmentTarget)player).getAttached(GUARD);
        if (source < 0 || guard == null || !guard.stillHolding(player) || player.isUsingItem() || player.isSleeping()
                || player.containerMenu != player.inventoryMenu || !SupplyItem.needed(player, use.kind)) {
            cancel(player);
            return;
        }
        if (player.level().getGameTime() - use.startedAt < use.kind.ticks) return;
        cancel(player);
        if (SupplyItem.restore(player, use.kind)) {
            inventory.removeItem(source, 1);
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
            player.awardStat(Stats.ITEM_USED.get(HeroItems.supplyItem(use.kind)));
        }
    }

    private SupplyReserve() {}
}
