package dev.apexduet.hero;

import dev.apexduet.hero.mixin.OctanePadHitAccess;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Quaternionf;
import java.util.*;

public final class OctanePadField {
    private static final Map<ServerLevel,List<Pad>> pads=new IdentityHashMap<>();
    private static final Map<UUID,Flight> flyers=new HashMap<>();
    private static final class Flight {
        final ServerPlayer player; final ServerLevel level; final long launch; final boolean rush, triple;
        int remaining; long next;
        Flight(ServerPlayer p,long t,boolean rush,int jumps){player=p;level=p.level();launch=t;next=t+3;this.rush=rush;triple=jumps==2;remaining=jumps;}
    }
    public static final class Target extends Interaction {
        private final Pad pad;
        Target(ServerLevel l,Pad pad){super(EntityTypes.INTERACTION,l);this.pad=pad;
            var access=(OctanePadHitAccess)(Object)this;access.apexduet$width(1.67f);access.apexduet$height(.31f);}
        @Override public boolean shouldBeSaved(){return false;}
        @Override public boolean skipAttackInteraction(Entity attacker){return false;}
        @Override public boolean canBeHitByProjectile(){return true;}
        public boolean hit(float amount){
            if(pad.dead||!Float.isFinite(amount)||amount<=0)return false;
            pad.hp=OctaneRules.remainingHealth(pad.hp,amount);
            if(level() instanceof ServerLevel level){
                var pt=position();level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,pt.x,pt.y+.16,pt.z,pad.hp<=0?22:6,.35,.10,.35,.08);
            }
            if(pad.hp<=0)pad.clear();
            return true;
        }
    }
    private static final class Pad {
        final UUID owner; final String squad; final boolean rush,triple; final Vec3 forward; final Quaternionf rotation;
        final long born; final Display.ItemDisplay display;
        final Map<UUID,Long> repeat=new HashMap<>();
        Vec3 pos,velocity; Target target; float hp=20; boolean landed,dead;
        Pad(ServerPlayer p,Vec3 f,Vec3 pos,Vec3 vel,Quaternionf rot,Display.ItemDisplay d,long now){
            this.pos=pos;velocity=vel;forward=f;rotation=rot;display=d;born=now;owner=p.getUUID();squad=p.getTeam()==null?null:p.getTeam().getName();
            var hero=Heroes.state(p);rush=hero.blue()==2;triple=hero.purple()==2;
        }
        void clear(){dead=true;display.discard();if(target!=null)target.discard();}
    }
    static boolean deploy(ServerPlayer p,long now){
        var l=p.level();var aim=p.getLookAngle().normalize();var f=Vec3.directionFromRotation(0,p.getYRot()).horizontal().normalize();
        var origin=p.getEyePosition().add(0,-.24,0);
        var start=origin.add(aim.scale(.4));
        if(!MaggieField.loaded(l,start)||l.clip(new ClipContext(origin,start,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS)return false;
        var vel=aim.scale(.89).add(0,.20,0);
        var q=new Quaternionf().rotationY((float)Math.atan2(f.x,f.z));
        var display=FieldModels.item(l,HeroItems.OCTANE_PAD,start,q,-1);if(display==null)return false;
        // Empty item model data means an inventory preview; negative clock means airborne/folded.
        FieldModels.foldedPad(display);
        var list=pads.computeIfAbsent(l,k->new ArrayList<>());
        var owned=list.stream().filter(a->a.owner.equals(p.getUUID())&&!a.dead).toList();
        if(owned.size()>=4)owned.getFirst().clear();
        list.add(new Pad(p,f,start,vel,q,display,now));
        OctaneAudio.PAD_THROW.at(l,start);
        return true;
    }
    static void tick(ServerLevel l){
        var list=pads.get(l);if(list==null)return;long now=l.getGameTime();
        list.removeIf(p->{
            if(p.dead||p.display.isRemoved()||!MaggieField.loaded(l,p.pos)||now-p.born>6000){p.clear();return true;}
            if(!p.landed){
                if(now-p.born>100){p.clear();return true;}
                Vec3 end=p.pos.add(p.velocity);if(!MaggieField.loaded(l,end)){p.clear();return true;}
                var hit=l.clip(new ClipContext(p.pos,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p.display));
                if(hit.getType()==HitResult.Type.MISS){p.pos=end;p.velocity=p.velocity.scale(.985).add(0,-.058,0);}
                else {
                    var n=Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i());p.pos=hit.getLocation().add(n.scale(.026));
                    if(hit.getDirection()==Direction.UP){
                        p.landed=true;p.target=new Target(l,p);p.target.setPos(p.pos);
                        if(!l.addFreshEntity(p.target)){p.clear();return true;}
                        FieldModels.itemClock(p.display,HeroItems.OCTANE_PAD,now);
                        OctaneAudio.PAD_LAND.at(l,p.pos);
                    }else{p.velocity=p.velocity.subtract(n.scale(1.18*p.velocity.dot(n))).scale(.65).add(0,-.058,0);}
                }
                FieldModels.pose(p.display,p.pos,p.rotation);
            }
            if(p.landed&&!p.dead){
                if(p.target.isRemoved()){p.clear();return true;}
                var area=AABB.ofSize(p.pos.add(0,.22,0),1.65,.56,1.65);
                for(var user:l.getEntitiesOfClass(ServerPlayer.class,area,e->e.isAlive()&&!e.isSpectator()&&!e.isPassenger()&&e.getDeltaMovement().y<=.12)){
                    if(p.repeat.getOrDefault(user.getUUID(),0L)>now)continue;
                    p.repeat.put(user.getUUID(),now+16);
                    Vec3 incoming=user.getKnownMovement().horizontal();Vec3 dir=incoming.lengthSqr()>.012?incoming.normalize():p.forward;
                    boolean low=user.isShiftKeyDown()||user.isSprinting();
                    launch(user,dir.scale(low?1.42:1.08).add(0,low?.76:.98,0));
                    (p.triple?OctaneAudio.PAD_LAUNCH_UPGRADED:OctaneAudio.PAD_LAUNCH).at(l,p.pos);
                    flyers.put(user.getUUID(),new Flight(user,now,p.rush&&(user.getUUID().equals(p.owner)||(p.squad!=null&&user.getTeam()!=null&&p.squad.equals(user.getTeam().getName()))),p.triple?2:1));
                    HeroNetwork.tell(user,HeroNetwork.PAD_FLIGHT,p.triple?2:1);
                }
            }
            return false;
        });
        if(list.isEmpty())pads.remove(l);
    }
    private static void launch(ServerPlayer p,Vec3 v){p.setDeltaMovement(v);p.resetFallDistance();p.needsSync=true;p.connection.send(new ClientboundSetEntityMotionPacket(p));}
    static void airJump(ServerPlayer p){
        var f=flyers.get(p.getUUID());long t=p.level().getGameTime();
        if(f==null||f.player!=p||f.level!=p.level()||f.remaining<1||f.next>t||p.onGround()||p.isPassenger()||p.isSpectator()||!p.isAlive())return;
        f.remaining--;f.next=t+4;
        launch(p,Vec3.directionFromRotation(0,p.getYRot()).horizontal().normalize().scale(1.1).add(0,.73,0));
        (f.triple?(f.remaining==0?OctaneAudio.PAD_THIRD:OctaneAudio.PAD_DOUBLE_UPGRADED):OctaneAudio.PAD_DOUBLE).on(p);
        HeroNetwork.tell(p,HeroNetwork.PAD_FLIGHT_REMAINING,f.remaining);
    }
    static void rider(ServerPlayer p){
        var f=flyers.get(p.getUUID());if(f==null)return;long t=p.level().getGameTime();
        if(f.player!=p||f.level!=p.level()||t-f.launch>240||!p.isAlive()||p.isSpectator()||p.isPassenger()||p.getAbilities().flying){end(p);return;}
        p.resetFallDistance();
        if(t>f.launch+3&&p.onGround()){end(p);if(f.rush)OctaneAbilities.padStim(p,t);}
    }
    record Contact(Target target,Vec3 point){}
    static Contact firstPad(ServerLevel level,Vec3 start,Vec3 end){
        var list=pads.get(level);if(list==null)return null;
        Contact nearest=null;double dist=start.distanceToSqr(end)+1e-7;
        for(var pad:list){
            if(!pad.landed||pad.dead||pad.target.isRemoved())continue;
            var box=pad.target.getBoundingBox();var pt=box.contains(start)?start:box.clip(start,end).orElse(null);
            if(pt!=null&&start.distanceToSqr(pt)<dist){nearest=new Contact(pad.target,pt);dist=start.distanceToSqr(pt);}
        }
        return nearest;
    }
    static void forget(ServerPlayer p){flyers.remove(p.getUUID());}
    private static void end(ServerPlayer p){
        forget(p);
        HeroNetwork.tell(p,HeroNetwork.PAD_FLIGHT_REMAINING,-1);
    }
    static void unload(ServerLevel l){var list=pads.remove(l);if(list!=null)list.forEach(Pad::clear);flyers.values().removeIf(f->f.level==l);}
    private OctanePadField(){}
}
