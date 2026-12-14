package dev.apexduet.hero;

import dev.apexduet.Duet;
import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

public final class Heroes {
    private static final float SHIELD_DAMAGE_FACTOR=.80f;
    public static final AttachmentType<HeroState> STATE=AttachmentRegistry.create(Duet.id("hero"),b->b
        .persistent(HeroState.CODEC).copyOnDeath().syncWith(HeroState.STREAM,AttachmentSyncPredicate.targetOnly()));
    private static final AttachmentType<Boolean> OCTANE_VISUAL=AttachmentRegistry.create(Duet.id("octane_visual"),b->b
        .persistent(Codec.BOOL).copyOnDeath().syncWith(net.minecraft.network.codec.ByteBufCodecs.BOOL,AttachmentSyncPredicate.all()));
    private static final AttachmentType<Double> EVO_FRACTION=AttachmentRegistry.create(Duet.id("evo_fraction"),
        b->b.persistent(Codec.DOUBLE).copyOnDeath());
    public static HeroState state(Player p) { return ((AttachmentTarget)p).getAttachedOrElse(STATE,HeroState.EMPTY); }
    public static boolean octaneVisual(Player p) { return ((AttachmentTarget)p).getAttachedOrElse(OCTANE_VISUAL,false); }
    static void set(ServerPlayer p,HeroState s) { ((AttachmentTarget)p).setAttached(STATE,s); }
    private static void setOctaneVisual(ServerPlayer p,boolean selected) {
        if (octaneVisual(p)!=selected) ((AttachmentTarget)p).setAttached(OCTANE_VISUAL,selected);
    }
    static void resetArmor(ServerPlayer player) {
        SupplyReserve.cancel(player);
        var owner = (AttachmentTarget)player;
        owner.removeAttached(EVO_FRACTION);
        set(player, state(player).resetArmor());
        if (player.isAlive()) player.setHealth(player.getMaxHealth());
    }
    public static void init() {
        HeroNetwork.init();
        KunaiNetwork.init();
        MaggieField.init();
        VantageAbilities.init();
        OctaneAbilities.init();
        PathfinderAbilities.init();
        ServerTickEvents.END_SERVER_TICK.register(server->{
            for (var p:server.getPlayerList().getPlayers()) {
                var s=state(p);
                // Reconcile persisted and respawned selections so every client sees the matching hand prop.
                setOctaneVisual(p,s.octane());
                TaczBridge.updateMovement(p,p.isAlive()&&!p.isSpectator()&&s.maggie(),s.blue()==1);
                if (s.active() && s.evolving() && p.isAlive() && !p.isSpectator() && p.tickCount%4==0)
                    set(p,s.shield(s.shield()+1,true));
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old,p,alive)->{
            var s=state(p);
            setOctaneVisual(p,s.octane());
            if (!alive && s.active()) set(p,s.shield(s.capacity(),false));
        });
    }
    private static ServerPlayer attacker(DamageSource source) {
        Entity actor=source.getEntity(), direct=source.getDirectEntity();
        if (actor instanceof ServerPlayer player) return player;
        if (direct instanceof ServerPlayer player) return player;
        if (direct instanceof TraceableEntity projectile && projectile.getOwner() instanceof ServerPlayer player) return player;
        return actor instanceof TraceableEntity projectile && projectile.getOwner() instanceof ServerPlayer player ? player : null;
    }
    public static float acceptedDamage(LivingEntity target,DamageSource source,float damage) {
        if (!(damage>0) || !Float.isFinite(damage) || target.level().isClientSide()) return damage;
        damage=VantageAbilities.modifyDamage(target,source,damage);
        float left=damage, shieldLoss=0;
        if (target instanceof ServerPlayer victim) {
            OctaneAbilities.damaged(victim);
            var s=state(victim);
            if (s.active()) {
                if (s.shield()>0 && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                    // Split the incoming hit before applying the shield's discount. Health never inherits it.
                    float covered=Math.min(damage,s.shield()/SHIELD_DAMAGE_FACTOR);
                    shieldLoss=covered==damage?Math.min(s.shield(),covered*SHIELD_DAMAGE_FACTOR):s.shield();
                    left=damage-covered;
                }
                if (shieldLoss>0 || s.evolving()) set(victim,s.shield(s.shield()-shieldLoss,false));
            }
        }
        FoxCombatEffects.acceptedHit(target,source,shieldLoss+Math.min(left,target.getHealth()+target.getAbsorptionAmount()));
        var p=attacker(source);
        if (p!=null && p!=target && !target.isSpectator() && !p.isSpectator() && state(p).active()) {
            if (state(p).maggie() && MaggieField.canDamage(p,target)) HeroNetwork.tell(p,HeroNetwork.MARK,target.getId());
            float dealt=shieldLoss+Math.min(left,target.getHealth()+target.getAbsorptionAmount());
            if (state(p).evo()<HeroState.PURPLE_EVO && dealt>0) {
                AttachmentTarget owner=(AttachmentTarget)p;
                double points=owner.getAttachedOrElse(EVO_FRACTION,0d)+dealt*HeroState.APEX_PER_HP;
                int whole=(int)points;
                owner.setAttached(EVO_FRACTION,points-whole);
                if (whole>0) award(p,whole);
            }
        }
        return left;
    }
    static boolean recharge(ServerPlayer p,float amount) {
        var s=state(p);
        if (!s.active() || s.shield()>=s.capacity()) return false;
        set(p,s.shield(s.shield()+amount,s.evolving()));
        return true;
    }
    private static void award(ServerPlayer p,int amount) {
        var s=state(p); if (s.evo()>=HeroState.PURPLE_EVO) return;
        var next=s.earn(amount); set(p,next);
        if (s.tier()!=next.tier()) HeroNetwork.tell(p,HeroNetwork.UPGRADE_READY,next.tier());
    }
    static void castDrill(ServerPlayer p, float pitch, float yaw) {
        if (!p.isAlive() || p.isSpectator() || !Float.isFinite(pitch) || !Float.isFinite(yaw)) return;
        var s = state(p);
        long now = p.level().getGameTime();
        if (!s.maggie() || s.drillCount(now) == 0) return;
        var aim = Vec3.directionFromRotation(Math.clamp(pitch, -90f, 90f), Mth.wrapDegrees(yaw)).normalize();
        if (MaggieField.drill(p, aim, s.purple() == 1, s.purple() == 2)) {
            set(p, s.useDrill(now));
            HeroModelPreference.recordAction(p, HeroModelPreference.ACTION_ABILITY, now);
            p.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
            HeroNetwork.tell(p, HeroNetwork.CAST_DRILL, 0);
            HeroNetwork.tell(p, HeroNetwork.CAST_TACTICAL, HeroState.MAGGIE);
        }
    }

    static void select(ServerPlayer p,int id) {
        if (!p.isAlive() || p.isSpectator() || !p.isHolding(HeroItems.TERMINAL)) return;
        var s=state(p);
        if (id==s.legend()) return;
        if (s.vantage()) VantageAbilities.clear(p);
        OctaneAbilities.onLegendChanged(p,id);
        SupplyReserve.cancel(p);
        set(p,s.select(id));
        HeroModelPreference.set(p,HeroModelPreference.enabled(p));
        setOctaneVisual(p,id==HeroState.OCTANE);
        if (id==HeroState.VANTAGE) VantageAbilities.onSelect(p);
        HeroNetwork.tell(p,HeroNetwork.SELECTED,id);
    }

    static void input(ServerPlayer p,int action) {
        if (!p.isAlive()||p.isSpectator()) return;
        int requested=switch (action) {
            case HeroNetwork.SELECT -> HeroState.MAGGIE;
            case HeroNetwork.SELECT_VANTAGE -> HeroState.VANTAGE;
            case HeroNetwork.SELECT_OCTANE -> HeroState.OCTANE;
            case HeroNetwork.SELECT_PATHFINDER -> HeroState.PATHFINDER;
            case HeroNetwork.CLEAR -> HeroState.NONE;
            default -> -1;
        };
        if (requested >= 0) {
            select(p,requested);
            return;
        }
        var s=state(p); long now=p.level().getGameTime();
        if (action==HeroNetwork.PAD_AIR_JUMP) { OctanePadField.airJump(p); return; }
        if (action==HeroNetwork.PATHFINDER_ZIPLINE_GRAB) { PathfinderAbilities.grabZipline(p); return; }
        if (action==HeroNetwork.PATHFINDER_SUPER_GRAPPLE) { PathfinderAbilities.superGrapple(p); return; }
        if (!s.active()) return;
        if (s.octane() && (action==HeroNetwork.STIM || action==HeroNetwork.JUMP_PAD)) {
            OctaneAbilities.use(p,action==HeroNetwork.STIM);
            return;
        }
        if (s.pathfinder()) {
            if (action==HeroNetwork.PATHFINDER_GRAPPLE) PathfinderAbilities.grapple(p);
            else if (action==HeroNetwork.PATHFINDER_ZIPLINE) PathfinderAbilities.zipline(p);
            else if ((action==HeroNetwork.GUNRUNNING || action==HeroNetwork.FIRE_BALL) && s.pendingTier()==2)
                set(p,s.blue(action==HeroNetwork.GUNRUNNING?1:2));
            else if ((action==HeroNetwork.BIG_DRILL || action==HeroNetwork.DRILLSLINGER) && s.pendingTier()==3)
                set(p,s.purple(action==HeroNetwork.BIG_DRILL?1:2));
            return;
        }
        if (s.vantage() && action>=VantageAbilities.PLACE && action<=VantageAbilities.SPOT) {
            VantageAbilities.input(p,action);
            return;
        }
        switch(action) {
            case HeroNetwork.DRILL -> castDrill(p, p.getXRot(), p.getYRot());
            case HeroNetwork.BALL -> {
                if (s.maggie() && s.ballAt()<=now && MaggieField.ball(p,s.blue()==2)) {
                    set(p,s.useBall(now));
                    HeroModelPreference.recordAction(p, HeroModelPreference.ACTION_ULTIMATE, now);
                    p.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,false);
                    HeroNetwork.tell(p,HeroNetwork.CAST_BALL,0);
                    HeroNetwork.tell(p,HeroNetwork.CAST_SUPER,HeroState.MAGGIE);
                }
            }
            case HeroNetwork.GUNRUNNING, HeroNetwork.FIRE_BALL -> {
                int choice=action==HeroNetwork.GUNRUNNING?1:2;
                if (s.pendingTier()==2) set(p,s.blue(choice));
            }
            case HeroNetwork.BIG_DRILL, HeroNetwork.DRILLSLINGER -> {
                int choice=action==HeroNetwork.BIG_DRILL?1:2;
                if (s.pendingTier()==3) set(p,s.purple(choice));
            }
        }
    }
    public static float damageFactor(LivingEntity target,DamageSource source) {
        float factor=MaggieField.fortified(target)&&!source.is(DamageTypeTags.BYPASSES_RESISTANCE)?.85f:1f;
        if (target instanceof ServerPlayer p && PathfinderAbilities.protectedByEnergizedZipline(p)) factor*=.5f;
        if (target instanceof ServerPlayer p && source.is(DamageTypeTags.IS_FIRE)) {
            var s=state(p); if (s.maggie()&&s.blue()==2) factor*=.5f;
        }
        return factor;
    }
    private Heroes() {}
}
