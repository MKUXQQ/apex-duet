package dev.apexduet.client;

import dev.apexduet.hero.HeirloomCombat;
import dev.apexduet.hero.HeirloomPoseNetwork;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Normal gameplay shares the selected source clip, rather than replaying a demo on the observer. */
public final class HeirloomPoseClient {
    public record Track(Weapon weapon, String clip, int variant, int sequence, float time) {}
    private static final Map<UUID, HeirloomPoseNetwork.Packet> ACTIONS = new HashMap<>();
    private static ClientLevel world;
    private static LocalPlayer sender;
    private static Track previous;
    private static ItemStack sentStack;
    private static int sentSlot;
    private static int refresh;

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(HeirloomPoseNetwork.Packet.TYPE, (packet, context) -> {
            var level = context.client().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())) return;
            useWorld(level);
            if (packet.weapon().isEmpty()) { ACTIONS.remove(packet.actor()); return; }
            Weapon weapon = Weapon.byId(packet.weapon());
            if (HeirloomPoseNetwork.valid(weapon, packet.clip(), packet.variant()) && Float.isFinite(packet.offset()))
                ACTIONS.put(packet.actor(), smoothSpinRefresh(weapon, packet));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> useWorld(null));
    }
    // Preserve the phase of a continuous spin across small timestamp fluctuations.
    private static HeirloomPoseNetwork.Packet smoothSpinRefresh(Weapon weapon, HeirloomPoseNetwork.Packet packet) {
        if ((weapon != Weapon.PRISM_KUNAI && weapon != Weapon.GREATSWORD && weapon != Weapon.RAIKIRI
                && weapon != Weapon.SHADOW_HOOK) || !packet.clip().equals("SPIN")) return packet;
        var prev = ACTIONS.get(packet.actor());
        if (prev == null || !prev.weapon().equals(packet.weapon()) || !prev.clip().equals(packet.clip())
                || packet.offset() <= prev.offset() || packet.tick() <= prev.tick()) return packet;
        float phase = prev.offset() + (packet.tick() - prev.tick()) * .05f;
        if (Math.abs(phase - packet.offset()) > .1001f) return packet;
        return new HeirloomPoseNetwork.Packet(packet.dimension(), packet.actor(), packet.weapon(),
                packet.clip(), packet.variant(), packet.tick(), phase);
    }
    static void tick(Minecraft client) {
        useWorld(client.level);
        LocalPlayer player = client.player;
        Track next = player == null ? null : local(player, 0);
        if (next != null && (!HeirloomCombat.wielding(player, next.weapon()) || HeroClient.busy())) next = null;
        if (sender != player) { sender = player; previous = null; sentStack = null; refresh = 0; }
        boolean changed = next == null ? previous != null : previous == null || next.weapon() != previous.weapon()
                || !next.clip().equals(previous.clip()) || next.variant() != previous.variant() || next.sequence() != previous.sequence()
                || sentStack != player.getMainHandItem() || sentSlot != player.getInventory().getSelectedSlot();
        if ((changed || next != null && ++refresh >= 20) && player != null
                && ClientPlayNetworking.canSend(HeirloomPoseNetwork.Request.TYPE)) {
            if (next == null) ClientPlayNetworking.send(new HeirloomPoseNetwork.Request("", "", 0, 0));
            else ClientPlayNetworking.send(new HeirloomPoseNetwork.Request(next.weapon().id(), next.clip(),
                    next.variant(), Math.clamp(next.time(), 0, HeirloomPoseNetwork.MAX_OFFSET)));
            previous = next; sentStack = player.getMainHandItem(); sentSlot = player.getInventory().getSelectedSlot(); refresh = 0;
        }
        if (world != null) ACTIONS.entrySet().removeIf(entry -> {
            var actor = world.getPlayerByUUID(entry.getKey());
            var packet = entry.getValue();
            return world.getGameTime() - packet.tick() > 1200 || actor != null
                    && !HeirloomCombat.wielding(actor, Weapon.byId(packet.weapon()));
        });
    }
    static Track view(Player player, float partial) {
        if (!(player.level() instanceof ClientLevel level)) return null;
        useWorld(level);
        if (player instanceof LocalPlayer local) return local(local, HeirloomClock.partial(local, partial));
        var packet = ACTIONS.get(player.getUUID());
        if (packet != null) {
            Weapon weapon = Weapon.byId(packet.weapon());
            if (HeirloomCombat.wielding(player, weapon)) {
                var track = new Track(weapon, packet.clip(), packet.variant(), (int) packet.tick(),
                        packet.offset() + Math.max(0, (level.getGameTime() - packet.tick() + partial) * .05f));
                if (HeirloomThirdPerson.loop(track) || track.time() <= HeirloomThirdPerson.duration(track) + .15f) return track;
            } else ACTIONS.remove(player.getUUID());
        }
        return carry(player, partial);
    }
    private static Track local(LocalPlayer player, float partial) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isUsingItem()) return null;
        for (Weapon weapon : Weapon.values()) if (weapon != Weapon.WRAITH_KUNAI && HeirloomCombat.wielding(player, weapon))
            return switch (weapon) {
                case DUET -> DuetClient.thirdPerson(player, partial);
                case FOX_BLADES -> FoxBladeHands.thirdPerson(player, partial);
                case PRISM_KUNAI -> PrismHands.track(player, partial);
                case GREATSWORD -> GreatswordHands.track(player, partial);
                case RAIKIRI -> RaikiriHands.track(player, partial);
                case SHADOW_HOOK -> ShadowHookHands.track(player, partial);
                case GRAND_SLAM -> GrandSlamHands.thirdPerson(player, partial);
                case BUTTERFLY_KNIFE -> OctanePov.thirdPerson(player, partial);
                case DORSAL_DAGGER -> DorsalDaggerHands.thirdPerson(player, partial);
                case RAPTOR_CLAW -> RaptorClawHands.thirdPerson(player, partial);
                case SERPENT_STING -> SerpentStingHands.thirdPerson(player, partial);
                default -> null;
            };
        return null;
    }
    static Track carry(Player player, float partial) {
        float time = (player.level().getGameTime() % 24000 + partial) * .05f;
        for (Weapon weapon : Weapon.values()) if (weapon != Weapon.WRAITH_KUNAI && HeirloomCombat.wielding(player, weapon)) {
            String clip = switch (weapon) {
                case DUET -> "REST"; case GRAND_SLAM -> "3";
                case BUTTERFLY_KNIFE -> player.isSprinting() ? "4" : "0";
                case GREATSWORD -> player.isCrouching() || player.isShiftKeyDown() ? "CROUCH"
                        : player.isSprinting() ? "SPRINT" : "IDLE";
                case RAPTOR_CLAW -> player.isFallFlying() ? "idle_airsprint" : !player.onGround() ? "idle_air"
                        : player.isCrouching() ? "crouch" : player.isSprinting() ? "sprint" : "idle_01";
                default -> "IDLE";
            };
            int variant = weapon == Weapon.GRAND_SLAM ? batCarry(player) : 0;
            return new Track(weapon, clip, variant, 0, time);
        }
        return null;
    }
    static int batCarry(Player player) {
        boolean low = player.isCrouching(), sprint = player.isSprinting();
        if (!player.onGround()) return low ? sprint ? GrandSlamRetail.CROUCH_AIR_SPRINT : GrandSlamRetail.CROUCH_AIR
                : sprint ? GrandSlamRetail.AIR_SPRINT : GrandSlamRetail.AIR;
        return low ? GrandSlamRetail.CROUCH : sprint ? GrandSlamRetail.SPRINT : GrandSlamRetail.IDLE;
    }
    private static void useWorld(ClientLevel next) {
        if (world != next) { world = next; ACTIONS.clear(); previous = null; sender = null; sentStack = null; refresh = 0; }
    }
    private HeirloomPoseClient() {}
}
