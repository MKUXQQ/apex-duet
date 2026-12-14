package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

public final class VantageAbilities {
    public static final int PLACE=20, LAUNCH=21, RECALL=22, DOUBLE_JUMP=23, RIFLE=24, ADS_ON=25, ADS_OFF=26,
            SIGHT=27, FIRE=28, SPOT=29, DEPLOY=PLACE, TOGGLE_RIFLE=RIFLE, TOGGLE_SCOPE=SIGHT;
    public static final int MAX_AMMO = 6, ROUND_TICKS = 40 * 20, TACTICAL_TICKS = VantageEcho.COOLDOWN, TAC_TICKS = TACTICAL_TICKS;
    private static final int SHOT_TICKS = 18, VULNERABLE_TICKS = 10 * 20, HOLSTER_SYNC_TICKS = 12;
    private static final float BASE_SHOT = 30f, FOLLOW_UP_SHOT = 45f;
    private static final double RANGE = 320;
    private static final ResourceKey<DamageType> MARK_SHOT = ResourceKey.create(Registries.DAMAGE_TYPE, Duet.id("snipers_mark"));
    private static final AttachmentType<VantageState> HUD = AttachmentRegistry.create(Duet.id("vantage_state"),
            b -> b.syncWith(VantageState.STREAM, AttachmentSyncPredicate.targetOnly()));
    private static final AttachmentType<VantageState.Charge> BANK = AttachmentRegistry.create(Duet.id("vantage_rounds"),
            b -> b.persistent(VantageState.Charge.CODEC).copyOnDeath());
    private static final AttachmentType<Long> RELOCATION = AttachmentRegistry.create(Duet.id("vantage_relocation"),
            b -> b.persistent(Codec.LONG).copyOnDeath());
    private record Pose(boolean rifle, boolean ads, boolean canted, long shot, long rifleAt, long adsAt, long cantAt) {
        static final Pose CLOSED = new Pose(false, false, false, -100, -1, -1, -1);
        static final StreamCodec<ByteBuf,Pose> STREAM = StreamCodec.composite(ByteBufCodecs.BOOL, Pose::rifle,
                ByteBufCodecs.BOOL, Pose::ads, ByteBufCodecs.BOOL, Pose::canted, ByteBufCodecs.VAR_LONG, Pose::shot,
                ByteBufCodecs.VAR_LONG, Pose::rifleAt, ByteBufCodecs.VAR_LONG, Pose::adsAt,
                ByteBufCodecs.VAR_LONG, Pose::cantAt, Pose::new);
    }
    private static final AttachmentType<Pose> POSE = AttachmentRegistry.create(Duet.id("vantage_rifle_pose"),
            b -> b.syncWith(Pose.STREAM, AttachmentSyncPredicate.all()));
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private static final class Session {
        final ServerPlayer owner;
        final ServerLevel level;
        final VantageEcho echo;
        final Map<UUID, Vulnerable> hits = new HashMap<>();
        VantageState.Scope scope = VantageState.Scope.CLOSED;
        VantageState.Scout scout = VantageState.Scout.EMPTY;
        long lastShot = -100, shieldRegens, lastSpotAttempt = -1;
        float shield = 15;
        int slot;
        boolean laserActive;
        Session(ServerPlayer owner) {
            this.owner = owner;
            this.level = owner.level();
            this.echo = new VantageEcho(owner);
            this.slot = owner.getInventory().getSelectedSlot();
        }
    }
    private record Vulnerable(LivingEntity target, PlayerTeam ownerTeam, PlayerTeam targetTeam, long until) {
        boolean active(Session s, long now) {
            return now < until && s.owner.isAlive() && !s.owner.isRemoved() && Heroes.state(s.owner).vantage()
                    && s.owner.level() == s.level && target.level() == s.level && !target.isRemoved() && target.isAlive()
                    && ownerTeam == s.owner.getTeam() && targetTeam == target.getTeam() && !s.owner.isAlliedTo(target);
        }
    }

    public static void init() {
        VantageEffects.init();
        VantageWhistle.init();
        VantageMarks.init();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var p : server.getPlayerList().getPlayers()) {
                if (active(p)) tick(p);
                else if (SESSIONS.containsKey(p.getUUID())) clear(p);
            }
            VantageMarks.tick(server);
        });
        ServerPlayerEvents.LEAVE.register(p -> { clear(p); VantageMarks.disconnect(p); });
        ServerPlayerEvents.AFTER_RESPAWN.register((old, next, alive) -> { clear(old); if (active(next)) tick(next); });
        ServerLevelEvents.UNLOAD.register((server, level) ->
                SESSIONS.values().removeIf(s -> { if (s.level != level) return false; discard(s); return true; }));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SESSIONS.values().forEach(VantageAbilities::discard);
            SESSIONS.clear();
            VantageMarks.stop();
        });
    }

    public static VantageState state(Player p) {
        return p == null ? VantageState.EMPTY : ((AttachmentTarget)p).getAttachedOrElse(HUD, VantageState.EMPTY);
    }
    private static Pose pose(Player p) {
        return p == null ? Pose.CLOSED : ((AttachmentTarget)p).getAttachedOrElse(POSE, Pose.CLOSED);
    }
    public static boolean rifleDrawn(Player p) { return pose(p).rifle; }
    public static boolean aiming(Player p) { return pose(p).ads; }
    public static boolean canted(Player p) { return pose(p).canted; }
    public static long lastShot(Player p) { return pose(p).shot; }
    public static long rifleChangedAt(Player p) { return pose(p).rifleAt; }
    public static long adsChangedAt(Player p) { return pose(p).adsAt; }
    public static long cantChangedAt(Player p) { return pose(p).cantAt; }
    public static boolean canScope(Player p) {
        return p != null && !p.isUsingItem() && !p.isSleeping() && SupplyReserve.active(p) == null
                && scopeHand(p.getMainHandItem()) && scopeHand(p.getOffhandItem());
    }
    public static boolean canOpenLens(Player p) { return canScope(p); }
    private static boolean scopeHand(ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (stack.is(Duet.BLADES) || stack.is(Duet.GRAND_SLAM)) return true;
        return stack.getItem().getClass() == Item.class && stack.getUseAnimation() == ItemUseAnimation.NONE
                && !stack.has(DataComponents.CONSUMABLE) && !stack.has(DataComponents.EQUIPPABLE)
                && !stack.has(DataComponents.BLOCKS_ATTACKS) && !stack.has(DataComponents.KINETIC_WEAPON);
    }
    private static boolean active(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && Heroes.state(p).vantage();
    }
    private static Session session(ServerPlayer p) {
        var s = SESSIONS.get(p.getUUID());
        if (s != null && (s.owner != p || s.level != p.level())) {
            discard(s); SESSIONS.remove(p.getUUID()); s = null;
        }
        if (s == null) {
            s = new Session(p);
            SESSIONS.put(p.getUUID(), s);
            VantageWhistle.equip(p);
        }
        return s;
    }
    private static void discard(Session s) {
        VantageEffects.clearLaser(s.owner);
        VantageWhistle.clear(s.owner);
        s.echo.close();
        s.hits.clear();
        VantageMarks.removeOwner(s.owner);
        var target = (AttachmentTarget)s.owner;
        if (target.hasAttached(HUD)) target.removeAttached(HUD);
        if (target.hasAttached(POSE)) target.removeAttached(POSE);
    }
    public static void clear(ServerPlayer p) {
        var s = SESSIONS.get(p.getUUID());
        if (s != null && s.owner == p) { SESSIONS.remove(p.getUUID()); discard(s); }
        else if (s == null) VantageMarks.removeOwner(p);
    }
    public static void onSelect(ServerPlayer p) {
        clear(p);
        var target = (AttachmentTarget)p;
        target.setAttached(BANK, VantageState.Charge.FULL);
        if (target.hasAttached(RELOCATION)) target.removeAttached(RELOCATION);
        sync(session(p));
    }

    private static void tick(ServerPlayer p) {
        var s = session(p);
        long now = p.level().getGameTime();
        int slot = p.getInventory().getSelectedSlot();
        if (s.slot != slot || p.isSleeping() || p.isUsingItem() || SupplyReserve.active(p) != null
                || p.containerMenu != p.inventoryMenu) {
            s.scope = VantageState.Scope.CLOSED;
            s.scout = VantageState.Scout.EMPTY;
        } else if (s.scope.ads() && !s.scope.rifle() && !canScope(p)) {
            s.scope = VantageState.Scope.CLOSED;
            s.scout = VantageState.Scout.EMPTY;
        }
        s.slot = slot;
        if (s.echo.tick(now)) {
            ((AttachmentTarget)p).setAttached(RELOCATION, now + TACTICAL_TICKS);
            HeroModelPreference.recordAction(p, HeroModelPreference.ACTION_ABILITY, now);
        }
        s.hits.values().removeIf(hit -> !hit.active(s, now));
        if (s.shield < 15 && now >= s.shieldRegens) s.shield = Math.min(15, s.shield + .25f);
        boolean scan = s.scope.ads() && (now + p.getId()) % 4 == 0;
        VantageWhistle.tick(p, now);
        long shotAge = now - s.lastShot;
        // Keep the shot's eight-second window while holstered; clients hide the
        // beam until the ultimate rifle is drawn again.
        boolean beam = s.laserActive && shotAge < VantageEffects.LASER_TICKS;
        boolean refreshBeam = beam && s.scope.rifle() && shotAge > 0 && shotAge % 2 == 0;
        AimTrace crosshair = scan || refreshBeam ? trace(p, p.getEyePosition(), p.getLookAngle()) : null;
        if (refreshBeam) {
            VantageEffects.laser(p, crosshair.point(), crosshair.impact());
        } else if (s.laserActive && !beam) {
            VantageEffects.clearLaser(p);
            s.laserActive = false;
        }
        if (s.scope.rifle() && s.lastShot >= 0 && now - s.lastShot == 6) VantageAudio.RIFLE_BOLT.play(p);
        if (scan) {
            LivingEntity hit = crosshair.entity();
            s.scout = hit != null && VantageMarks.eligible(p, hit) ? scout(p, hit, now) : VantageState.Scout.EMPTY;
        }
        sync(s);
    }

    private static void sync(Session s) {
        var p = s.owner;
        var at = (AttachmentTarget)p;
        long now = s.level.getGameTime();
        var saved = at.getAttachedOrElse(BANK, VantageState.Charge.FULL);
        var rounds = saved.at(now);
        if (!rounds.equals(saved)) at.setAttached(BANK, rounds);
        var snapshot = new VantageState(rounds, s.scope, s.scout, at.getAttachedOrElse(RELOCATION, 0L),
                s.echo.target(now), s.echo.jumpUntil(), s.lastShot, s.shield);
        if (!snapshot.equals(at.getAttached(HUD))) at.setAttached(HUD, snapshot);
        Pose previous = at.getAttachedOrElse(POSE, Pose.CLOSED);
        long rifleAt = previous.rifle != s.scope.rifle() ? now : previous.rifleAt;
        long adsAt = previous.ads != s.scope.ads() ? now : previous.adsAt;
        long cantAt = previous.canted != s.scope.canted() ? now : previous.cantAt;
        long lastChange = Math.max(rifleAt, Math.max(adsAt, cantAt));
        if (!s.scope.rifle() && !s.scope.ads() && (lastChange < 0 || now - lastChange > HOLSTER_SYNC_TICKS)) {
            if (at.hasAttached(POSE)) at.removeAttached(POSE);
        } else {
            var next = new Pose(s.scope.rifle(), s.scope.ads(), s.scope.canted(), s.lastShot, rifleAt, adsAt, cantAt);
            if (!next.equals(previous)) at.setAttached(POSE, next);
        }
    }

    public static void input(ServerPlayer p, int action) {
        if (!active(p)) return;
        var s = session(p);
        long now = s.level.getGameTime();
        switch (action) {
            case ADS_OFF -> {
                s.scope = new VantageState.Scope(s.scope.rifle(), s.scope.canted(), false);
                s.scout = VantageState.Scout.EMPTY;
            }
            case RECALL -> s.echo.recall();
            case PLACE -> {
                if (!p.isSleeping() && s.echo.place()) {
                    HeroNetwork.tell(p, HeroNetwork.CAST_TACTICAL, HeroState.VANTAGE);
                }
            }
            case LAUNCH -> {
                if (s.echo.requestLaunch(now, ((AttachmentTarget)p).getAttachedOrElse(RELOCATION, 0L))) {
                    HeroNetwork.tell(p, HeroNetwork.CAST_TACTICAL, HeroState.VANTAGE);
                }
            }
            case DOUBLE_JUMP -> s.echo.doubleJump(now);
            case RIFLE -> {
                if (p.isSleeping() || SupplyReserve.active(p) != null || p.containerMenu != p.inventoryMenu) return;
                if (p.isUsingItem()) p.stopUsingItem();
                s.scope = new VantageState.Scope(!s.scope.rifle(), false, false);
                s.scout = VantageState.Scout.EMPTY;
                s.slot = p.getInventory().getSelectedSlot();
                if (s.scope.rifle()) {
                    VantageAudio.RIFLE_DRAW.play(p);
                    HeroModelPreference.recordAction(p, HeroModelPreference.ACTION_ULTIMATE, now);
                    HeroNetwork.tell(p, HeroNetwork.CAST_SUPER, HeroState.VANTAGE);
                }
                else VantageAudio.RIFLE_HOLSTER.play(p);
            }
            case ADS_ON -> {
                if (p.isSleeping() || p.isUsingItem() || SupplyReserve.active(p) != null || p.containerMenu != p.inventoryMenu
                        || !s.scope.rifle() && !canScope(p)) return;
                if (s.scope.ads()) return;
                VantageAudio.RIFLE_ADS.self(p);
                if (Heroes.state(p).blue() == 1) {
                    var border = p.level().getWorldBorder();
                    p.sendOverlayMessage(Component.translatable("vantage.apexduet.ring", Math.round(border.getCenterX()),
                            Math.round(border.getCenterZ()), Math.round(border.getSize() * .5)));
                }
                s.slot = p.getInventory().getSelectedSlot();
                s.scope = new VantageState.Scope(s.scope.rifle(), s.scope.canted(), true);
            }
            case SIGHT -> {
                if (!s.scope.rifle() || !s.scope.ads()) return;
                s.scope = new VantageState.Scope(true, !s.scope.canted(), true);
                VantageAudio.RIFLE_ADS.self(p);
            }
            default -> { return; } // A spot or shot requires the separate, directed aim payload.
        }
        sync(s);
    }

    public static void spot(ServerPlayer p, float pitch, float yaw) {
        if (!active(p) || !Float.isFinite(pitch) || !Float.isFinite(yaw) || p.isUsingItem()
                || p.isSleeping() || SupplyReserve.active(p) != null || p.containerMenu != p.inventoryMenu) return;
        var s = session(p);
        if (!s.scope.ads() || s.slot != p.getInventory().getSelectedSlot() || !s.scope.rifle() && !canScope(p)) return;
        long now = s.level.getGameTime();
        if (s.lastSpotAttempt == now) return;
        s.lastSpotAttempt = now;
        LivingEntity hit = trace(p, p.getEyePosition(), aim(pitch, yaw)).entity();
        if (hit == null || !VantageMarks.add(p, hit, now)) return;
        VantageAudio.SPOT.self(p);
        var at = (AttachmentTarget)p;
        at.setAttached(BANK, at.getAttachedOrElse(BANK, VantageState.Charge.FULL).reward(now));
        s.scout = scout(p, hit, now);
        if (Heroes.state(p).purple() == 1 && hit instanceof ServerPlayer leader && leader.getTeam() != null) {
            for (var peer : s.level.players())
                if (peer != leader && VantageMarks.teammate(leader, peer) && peer.distanceToSqr(leader) <= 96 * 96)
                    VantageMarks.add(p, peer, now);
        }
        sync(s);
    }

    public static void fire(ServerPlayer p, float pitch, float yaw) {
        if (!active(p) || !Float.isFinite(pitch) || !Float.isFinite(yaw) || p.isUsingItem()
                || p.isSleeping() || SupplyReserve.active(p) != null || p.containerMenu != p.inventoryMenu) return;
        var s = session(p);
        long now = s.level.getGameTime();
        if (!s.scope.rifle() || s.slot != p.getInventory().getSelectedSlot() || now - s.lastShot < SHOT_TICKS) return;
        var at = (AttachmentTarget)p;
        var rounds = at.getAttachedOrElse(BANK, VantageState.Charge.FULL).at(now);
        if (rounds.rounds() == 0) return;
        s.lastShot = now;
        at.setAttached(BANK, rounds.spend(now));
        VantageAudio.RIFLE_FIRE.play(p);
        var trace = trace(p, p.getEyePosition(), aim(pitch, yaw));
        s.laserActive = true;
        var pad=OctanePadField.firstPad(s.level,p.getEyePosition(),trace.point());
        if(pad!=null){
            VantageEffects.shot(p,pad.point(),true);pad.target().hit(BASE_SHOT);sync(s);return;
        }
        VantageEffects.shot(p, trace.point(), trace.impact());
        LivingEntity hit = trace.entity();
        if (hit != null && MaggieField.canDamage(p, hit)) {
            var previous = s.hits.get(hit.getUUID());
            boolean repeat = previous != null && previous.target == hit && previous.active(s, now);
            var type = s.level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(MARK_SHOT);
            if (hit.hurtServer(s.level, new DamageSource(type, p, p), repeat ? FOLLOW_UP_SHOT : BASE_SHOT))
                s.hits.put(hit.getUUID(), new Vulnerable(hit, p.getTeam(), hit.getTeam(), now + VULNERABLE_TICKS));
        }
        sync(s);
    }

    private static Vec3 aim(float pitch, float yaw) {
        return Vec3.directionFromRotation(Math.clamp(pitch, -90f, 90f), Mth.wrapDegrees(yaw)).normalize();
    }
    public record AimTrace(Vec3 point, LivingEntity entity, boolean impact) {}

    public static AimTrace trace(Player p, Vec3 from, Vec3 dir) {
        Vec3 to = from.add(dir.scale(RANGE));
        // Stop at the simulation boundary rather than loading chunks for a scope.
        for (double d = 8; d <= RANGE; d += 8) {
            if (MaggieField.loaded(p.level(), from.add(dir.scale(d)))) continue;
            double low = d - 8, high = d;
            for (int i=0; i<7; i++) {
                double mid = (low + high) * .5;
                if (MaggieField.loaded(p.level(), from.add(dir.scale(mid)))) low = mid; else high = mid;
            }
            to = from.add(dir.scale(low));
            break;
        }
        var block = MaggieField.trace(p.level(), from, to);
        if (block.getType() != HitResult.Type.MISS) to = block.getLocation();
        // Short segments avoid a 320-block-wide entity query when looking diagonally.
        double length = from.distanceTo(to);
        for (double d = 0; d < length; d += 24) {
            Vec3 a = from.add(dir.scale(d)), b = from.add(dir.scale(Math.min(d + 24, length)));
            double best = Double.POSITIVE_INFINITY;
            AimTrace first = null;
            for (var e : p.level().getEntitiesOfClass(LivingEntity.class, new AABB(a, b).inflate(.08),
                    e -> e != p && e.isAlive() && !e.isSpectator() && !e.isPassengerOfSameVehicle(p))) {
                var box = e.getBoundingBox();
                Vec3 enter = box.contains(a) ? a : box.clip(a, b).orElse(null);
                if (enter == null) continue;
                double distance = a.distanceToSqr(enter);
                if (distance < best) { best = distance; first = new AimTrace(enter, e, true); }
            }
            if (first != null) return first;
        }
        return new AimTrace(to, null, block.getType() != HitResult.Type.MISS);
    }
    private static VantageState.Scout scout(ServerPlayer p, LivingEntity target, long now) {
        int tier = target.getArmorValue() > 0 ? Math.clamp((target.getArmorValue() + 6) / 7, 1, 3) : 0;
        int count = 1;
        float shield = target.getAbsorptionAmount();
        if (target instanceof ServerPlayer enemy) {
            var hero = Heroes.state(enemy);
            if (hero.active()) { tier = hero.tier(); shield += hero.shield(); }
            if (enemy.getTeam() != null)
                count = (int)p.level().players().stream().filter(other -> other.isAlive() && !other.isSpectator()
                        && VantageMarks.teammate(enemy, other)).count();
        }
        return new VantageState.Scout(target.getId(), tier, count, target.getHealth(), shield, p.distanceTo(target), now + 6);
    }

    public static float modifyDamage(LivingEntity target, DamageSource source, float damage) {
        if (!(target.level() instanceof ServerLevel level) || !(damage > 0) || !Float.isFinite(damage)) return damage;
        if (source.is(DamageTypes.FALL) && target instanceof ServerPlayer p && active(p)) {
            var s = SESSIONS.get(p.getUUID());
            if (s != null && s.owner == p && s.level == level && s.echo.catchLanding(level.getGameTime())) return 0;
        }
        if (!source.is(MARK_SHOT)) {
            var dealer = source.getEntity() instanceof ServerPlayer p ? p
                    : source.getDirectEntity() instanceof TraceableEntity t && t.getOwner() instanceof ServerPlayer p ? p : null;
            if (dealer != null && dealer != target) {
                for (var s : SESSIONS.values()) {
                    var hit = s.hits.get(target.getUUID());
                    if (hit != null && hit.target == target && hit.active(s, level.getGameTime())
                            && VantageMarks.teammate(s.owner, dealer)) { damage *= 1.15f; break; }
                }
            }
        }
        if (target instanceof ServerPlayer p && active(p) && Heroes.state(p).purple() == 2
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && !source.is(DamageTypeTags.BYPASSES_SHIELD)) {
            var s = session(p);
            var origin = source.getSourcePosition();
            if (s.scope.ads() && s.scope.rifle() && s.shield > 0 && origin != null && source.getEntity() != p
                    && origin.subtract(p.getEyePosition()).normalize().dot(p.getLookAngle()) > .45) {
                float absorbed = Math.min(damage, s.shield);
                s.shield -= absorbed;
                s.shieldRegens = level.getGameTime() + 8 * 20;
                sync(s);
                damage -= absorbed;
            }
        }
        return damage;
    }
    public static float modifyIncoming(LivingEntity target, DamageSource source, float damage) {
        return modifyDamage(target, source, damage);
    }
    private VantageAbilities() {}
}
