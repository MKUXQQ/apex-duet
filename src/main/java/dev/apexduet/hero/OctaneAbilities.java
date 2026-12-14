package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.util.*;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;

public final class OctaneAbilities {
    public static final int STIM_DURATION=120, STIM_COOLDOWN=14, SURGE_COOLDOWN=400, PAD_COOLDOWN=90*20;
    public static final float STIM_HEALTH_COST=20f/HeroState.APEX_PER_HP;
    private static AttributeModifier speed(double amount){return new AttributeModifier(Duet.id("octane_stim_speed"),amount,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);}
    private static final AttributeModifier WALK=speed(.35),RUN=speed(.45);
    private static final AttachmentType<State> STATE=AttachmentRegistry.create(Duet.id("octane_abilities"),b->b.persistent(State.CODEC).copyOnDeath().syncWith(State.STREAM,AttachmentSyncPredicate.all()));
    private static final Map<UUID,Long> hurt=new HashMap<>(), rush=new HashMap<>();
    // Only play a withdrawal for an injection heard in this life, dimension and session.
    private record Withdrawal(ServerLevel level,long at,OctaneAudio sound){}
    private static final Map<ServerPlayer,Withdrawal> withdrawals=new IdentityHashMap<>();
    public record State(long stimUntil,long stimReady,long padReady,long reserve,long surgeUntil,long surgeReady){
        static final State EMPTY=new State(0,0,0,0,0,0);
        static final Codec<State> CODEC=RecordCodecBuilder.create(i->i.group(
            Codec.LONG.optionalFieldOf("stim_until",0L).forGetter(State::stimUntil),Codec.LONG.optionalFieldOf("stim_ready",0L).forGetter(State::stimReady),
            Codec.LONG.optionalFieldOf("pad_ready",0L).forGetter(State::padReady),Codec.LONG.optionalFieldOf("reserve",0L).forGetter(State::reserve),
            Codec.LONG.optionalFieldOf("surge_until",0L).forGetter(State::surgeUntil),Codec.LONG.optionalFieldOf("surge_ready",0L).forGetter(State::surgeReady)).apply(i,State::new));
        static final StreamCodec<ByteBuf,State> STREAM=StreamCodec.composite(ByteBufCodecs.VAR_LONG,State::stimUntil,ByteBufCodecs.VAR_LONG,State::stimReady,
            ByteBufCodecs.VAR_LONG,State::padReady,ByteBufCodecs.VAR_LONG,State::reserve,ByteBufCodecs.VAR_LONG,State::surgeUntil,ByteBufCodecs.VAR_LONG,State::surgeReady,State::new);
        public int charges(long now){return (padReady<=now?1:0)+(reserve<=now?1:0);}
        public long nextStim(long now){return stimUntil>now?Math.max(stimReady,Math.min(stimUntil,surgeReady)):stimReady;}
        public boolean canStim(long now){return nextStim(now)<=now;}
        State spentPad(long now){long last=Math.max(reserve,padReady);return new State(stimUntil,stimReady,last,Math.max(now,last)+PAD_COOLDOWN,surgeUntil,surgeReady);}
        State stop(){return new State(0,0,padReady,reserve,0,surgeReady);}
    }
    public static State state(Player p){return ((AttachmentTarget)p).getAttachedOrElse(STATE,State.EMPTY);}
    private static void set(Player p,State s){((AttachmentTarget)p).setAttached(STATE,s);}
    public static void init(){
        ServerTickEvents.END_SERVER_TICK.register(server->{for(var p:server.getPlayerList().getPlayers()){OctanePadField.rider(p);tick(p);}});
        ServerTickEvents.END_LEVEL_TICK.register(OctanePadField::tick);
        ServerLevelEvents.UNLOAD.register((s,l)->OctanePadField.unload(l));
        ServerPlayerEvents.LEAVE.register(p->{OctanePadField.forget(p);withdrawals.remove(p);rush.remove(p.getUUID());hurt.remove(p.getUUID());apply(p,false);});
        ServerPlayerEvents.AFTER_RESPAWN.register((old,p,alive)->{OctanePadField.forget(old);withdrawals.remove(old);rush.remove(old.getUUID());hurt.remove(old.getUUID());set(p,state(p).stop());});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->withdrawals.clear());
    }
    public static void onLegendChanged(ServerPlayer p,int id){if(id!=HeroState.OCTANE){set(p,state(p).stop());withdrawals.remove(p);rush.remove(p.getUUID());apply(p,false);}}
    static void damaged(ServerPlayer p){if(Heroes.state(p).octane())hurt.put(p.getUUID(),p.level().getGameTime());}
    static void padStim(ServerPlayer p,long now){rush.put(p.getUUID(),now+STIM_DURATION);apply(p,true);}
    public static void use(ServerPlayer p,boolean stim){
        if(!p.isAlive()||p.isSpectator()||!Heroes.state(p).octane())return;
        long t=p.level().getGameTime();var s=state(p);var h=Heroes.state(p);
        if(!stim){
            if(s.charges(t)==0||!OctanePadField.deploy(p,t))return;
            set(p,s.spentPad(t));
            HeroModelPreference.recordAction(p,HeroModelPreference.ACTION_ULTIMATE,t);
            HeroNetwork.tell(p,HeroNetwork.CAST_PAD,0);
            HeroNetwork.tell(p,HeroNetwork.CAST_SUPER,HeroState.OCTANE);
            return;
        }
        if(!s.canStim(t))return;
        boolean surge=s.stimUntil>t;
        int duration=STIM_DURATION;
        if(surge){
            duration=OctaneRules.surgeTicks(h,p.getHealth(),p.getMaxHealth());
        }else{
            float cost=OctaneRules.cost(h);
            p.setHealth(Math.max(Math.min(1,p.getHealth()),p.getHealth()-cost));
            damaged(p);
        }
        set(p,new State(t+duration,t+STIM_COOLDOWN,s.padReady,s.reserve,surge?t+duration:0,surge?t+SURGE_COOLDOWN:s.surgeReady));
        HeroModelPreference.recordAction(p,HeroModelPreference.ACTION_ABILITY,t);
        apply(p,true);HeroNetwork.tell(p,HeroNetwork.CAST_STIM,surge?1:0);
        (surge ? OctaneAudio.SURGE : OctaneAudio.STIM).on(p);
        withdrawals.put(p,new Withdrawal(p.level(),t+duration,surge ? OctaneAudio.SURGE_END : OctaneAudio.STIM_END));
        HeroNetwork.tell(p,HeroNetwork.CAST_TACTICAL,HeroState.OCTANE);
    }
    private static void tick(ServerPlayer p){
        long now=p.level().getGameTime();var s=state(p);boolean oct=Heroes.state(p).octane()&&p.isAlive()&&!p.isSpectator();
        var withdrawal=withdrawals.get(p);
        if(withdrawal!=null){
            if(!oct||withdrawal.level()!=p.level()||withdrawal.at()!=s.stimUntil())withdrawals.remove(p);
            else if(now>=withdrawal.at()){
                withdrawals.remove(p);
                if(now==withdrawal.at())withdrawal.sound().on(p);
            }
        }
        long until=rush.getOrDefault(p.getUUID(),0L);if(until!=0&&until<=now)rush.remove(p.getUUID());
        apply(p,(oct&&s.stimUntil>now)||(until>now&&p.isAlive()&&!p.isSpectator()));
        if(oct&&p.tickCount%10==0&&p.getHealth()<p.getMaxHealth()&&(s.surgeUntil>now||(s.stimUntil<=now&&now-hurt.getOrDefault(p.getUUID(),-120L)>=120))){
            float missing=1-p.getHealth()/p.getMaxHealth();
            p.heal((2+4*missing)/HeroState.APEX_PER_HP*.5f);
        }
    }
    private static void apply(ServerPlayer p,boolean enabled){
        var attr=p.getAttribute(Attributes.MOVEMENT_SPEED);if(attr==null)return;
        var desired=p.isSprinting()?RUN:WALK;var old=attr.getModifier(WALK.id());
        if(old!=null&&(!enabled||old.amount()!=desired.amount()))attr.removeModifier(WALK.id());
        if(enabled&&!attr.hasModifier(WALK.id()))attr.addTransientModifier(desired);
    }
    private OctaneAbilities(){}
}
