package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Server-authorized presentation state; it never changes combat or inventory. */
public final class KunaiNetwork {
    public static final int START=0, RELEASE=1, CLEAR=2;
    private static final Set<String> CLIPS=Set.of(
            "idle_to_sprint","sprint_to_idle","sprint_to_crouch","crouch_to_sprint",
            "regrip_to_crouch","regrip_to_idle","drawfirst","draw","draw_asl",
            "draw_braceScrape","draw_pinkySpin","draw_slamDown","draw_sprinting",
            "drawsprint_twirl","drawsprint_voidwalker","inspect","inspect_generic",
            "inspect_fly","inspect_portal","inspect_sweaty","inspect_file","inspect_insignia",
            "melee_idle","melee_idle_swipe","melee_crouch","melee_jump",
            "melee_jump_airsprint","melee_sliding","melee_sprinting","melee_doorKick",
            "holster","holster_sprinting","kunai_spin");
    private static final Map<ServerPlayer,Packet> ACTIVE=new WeakHashMap<>();
    private record Held(ItemStack stack,int slot){}
    private static final Map<ServerPlayer,Held> HELD=new WeakHashMap<>();
    private static final Map<String,Float> DURATIONS=loadDurations();
    private static boolean initialized;

    public record Request(int kind,String clip,float offset) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(Identifier.fromNamespaceAndPath(Duet.MOD_ID, "kunai_action_request"));
        public static final StreamCodec<ByteBuf,Request> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::kind,ByteBufCodecs.STRING_UTF8,Request::clip,
                ByteBufCodecs.FLOAT,Request::offset,Request::new);
        @Override public Type<Request> type(){return TYPE;}
    }

    public record Packet(Identifier dimension,int actorId,int kind,String clip,long startTick,long tick,float offset)
            implements CustomPacketPayload {
        public static final Type<Packet> TYPE=new Type<>(Identifier.fromNamespaceAndPath(Duet.MOD_ID, "kunai_action"));
        public static final StreamCodec<ByteBuf,Packet> CODEC=StreamCodec.composite(
                Identifier.STREAM_CODEC,Packet::dimension,ByteBufCodecs.VAR_INT,Packet::actorId,
                ByteBufCodecs.VAR_INT,Packet::kind,ByteBufCodecs.STRING_UTF8,Packet::clip,
                ByteBufCodecs.VAR_LONG,Packet::startTick,ByteBufCodecs.VAR_LONG,Packet::tick,
                ByteBufCodecs.FLOAT,Packet::offset,Packet::new);
        @Override public Type<Packet> type(){return TYPE;}
    }

    public static boolean validClip(String clip){return CLIPS.contains(clip);}
    public static float clipDuration(String clip){return DURATIONS.getOrDefault(clip,0f);}
    public static float presentationDuration(String clip){
        return clip.equals("inspect_insignia")?5.70f:clipDuration(clip);
    }

    public static void init(){
        if(initialized)return;
        initialized=true;
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Packet.TYPE,Packet.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->{
            ServerPlayer actor=ctx.player();
            Packet previous=ACTIVE.get(actor);
            if(request.kind==CLEAR){
                // Clearing owns no presentation other than this sender's existing action.
                if(previous!=null){ACTIVE.remove(actor);HELD.remove(actor);publish(actor,cleared(previous,actor.level().getGameTime()));}
                return;
            }
            if(!wielding(actor))return;
            long now=actor.level().getGameTime();
            Packet next;
            if(request.kind==START&&validClip(request.clip)){
                float offset=request.clip.equals("kunai_spin")&&Float.isFinite(request.offset)
                        ?Math.clamp(request.offset,0,clipDuration(request.clip)):0;
                next=new Packet(actor.level().dimension().identifier(),actor.getId(),START,request.clip,now,now,offset);
            }else if(request.kind==RELEASE&&previous!=null&&previous.kind==START
                    &&previous.clip.equals("kunai_spin")){
                next=new Packet(previous.dimension,actor.getId(),RELEASE,previous.clip,previous.startTick,now,previous.offset);
            }else return;
            ACTIVE.put(actor,next);HELD.put(actor,new Held(actor.getMainHandItem(),actor.getInventory().getSelectedSlot()));publish(actor,next);
        });
        EntityTrackingEvents.START_TRACKING.register((entity,viewer)->{
            if(entity instanceof ServerPlayer actor&&wielding(actor)){
                Packet packet=ACTIVE.get(actor);
                if(packet!=null&&sameHeld(actor)&&!expired(packet,actor.level().getGameTime())
                        &&packet.dimension.equals(viewer.level().dimension().identifier())
                        &&ServerPlayNetworking.canSend(viewer,Packet.TYPE))ServerPlayNetworking.send(viewer,packet);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            var it=ACTIVE.entrySet().iterator();
            while(it.hasNext()){
                var entry=it.next();ServerPlayer actor=entry.getKey();Packet packet=entry.getValue();
                if(!wielding(actor)||!sameHeld(actor)||!packet.dimension.equals(actor.level().dimension().identifier())
                        ||expired(packet,actor.level().getGameTime())){
                    it.remove();HELD.remove(actor);publish(actor,cleared(packet,actor.level().getGameTime()));
                }
            }
        });
    }

    private static boolean wielding(ServerPlayer actor){
        return !actor.isRemoved()&&HeirloomCombat.wielding(actor,HeroActionCatalog.Weapon.WRAITH_KUNAI);
    }
    private static boolean sameHeld(ServerPlayer actor){
        Held held=HELD.get(actor);
        return held!=null&&held.stack==actor.getMainHandItem()&&held.slot==actor.getInventory().getSelectedSlot();
    }

    private static boolean expired(Packet packet,long now){
        if(packet.kind==RELEASE)return now-packet.tick>3;
        return !packet.clip.equals("kunai_spin")
                &&(now-packet.startTick)*.05f>=presentationDuration(packet.clip)+.20f;
    }

    private static Map<String,Float> loadDurations(){
        try(var stream=KunaiNetwork.class.getResourceAsStream("/assets/apexduet/animations/kunai_motion.bin")){
            if(stream==null)throw new IOException("Missing classic Kunai motion library");
            var in=new DataInputStream(new BufferedInputStream(stream));
            if(in.readInt()!=0x4b4e5532)throw new IOException("Invalid Kunai motion header");
            int count=in.readInt();
            if(count<1||count>128)throw new IOException("Invalid Kunai motion count");
            var durations=new HashMap<String,Float>();
            for(int i=0;i<count;i++){
                String name=in.readUTF();int frames=in.readInt();float fps=in.readFloat();
                in.readBoolean();int channels=in.readInt();
                if(frames<1||frames>2000||!Float.isFinite(fps)||fps<=0||channels!=54)
                    throw new IOException("Invalid Kunai track: "+name);
                if(durations.put(name,(frames-1)/fps)!=null)throw new IOException("Duplicate Kunai track: "+name);
                in.skipNBytes((long)frames*channels*Float.BYTES);
            }
            if(in.read()!=-1)throw new IOException("Unexpected Kunai motion data");
            durations.put("inspect",durations.getOrDefault("inspect_generic",0f));
            durations.put("kunai_spin",durations.getOrDefault("regrip_to_crouch",0f)
                    +durations.getOrDefault("regrip_to_idle",0f));
            for(String clip:CLIPS)if(durations.getOrDefault(clip,0f)<=0)
                throw new IOException("Missing Kunai action duration: "+clip);
            return Map.copyOf(durations);
        }catch(IOException e){throw new UncheckedIOException(e);}
    }

    private static Packet cleared(Packet packet,long now){
        return new Packet(packet.dimension,packet.actorId,CLEAR,"",packet.startTick,now,0);
    }

    private static void publish(ServerPlayer actor,Packet packet){
        // Include spectators and players who start tracking the actor later.
        for(ServerPlayer viewer:actor.level().getServer().getPlayerList().getPlayers())
            if(packet.dimension.equals(viewer.level().dimension().identifier())
                    &&ServerPlayNetworking.canSend(viewer,Packet.TYPE))ServerPlayNetworking.send(viewer,packet);
    }

    private KunaiNetwork(){}
}
