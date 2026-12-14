package dev.apexduet.client;

import dev.apexduet.hero.KunaiNetwork;
import dev.apexduet.hero.HeroActionCatalog.Action;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import dev.apexduet.hero.HeirloomCombat;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import static dev.apexduet.client.KunaiMotion.*;

/** Render-time state belongs to the observed entity, never to the viewer's hands. */
public final class KunaiRemoteActions {
    record View(Sample sample,Clip action,float time){}
    private record Playback(Clip clip,long started,long released,float offset,Sample entry,long received){}
    private static final Map<Integer,Playback> ACTIONS=new HashMap<>();
    private static ClientLevel world;
    private static boolean initialized;

    public static void init(){
        if(initialized)return;
        initialized=true;
        ClientPlayNetworking.registerGlobalReceiver(KunaiNetwork.Packet.TYPE,(packet,ctx)->{
            ClientLevel level=ctx.client().level;
            if(level==null||!level.dimension().identifier().equals(packet.dimension()))return;
            useWorld(level);
            if(packet.kind()==KunaiNetwork.CLEAR){ACTIONS.remove(packet.actorId());return;}
            if(!KunaiNetwork.validClip(packet.clip()))return;
            Clip clip=clip(packet.clip());
            Playback before=ACTIONS.get(packet.actorId());
            if(packet.kind()==KunaiNetwork.RELEASE){
                Sample entry=before!=null&&before.started==packet.startTick()?before.entry:null;
                ACTIONS.put(packet.actorId(),new Playback(clip,packet.startTick(),packet.tick(),packet.offset(),entry,level.getGameTime()));
            }else if(packet.kind()==KunaiNetwork.START){
                Sample entry=null;
                if(level.getEntity(packet.actorId()) instanceof Player player)
                    entry=view(player,0).sample;
                ACTIONS.put(packet.actorId(),new Playback(clip,packet.startTick(),-1,packet.offset(),entry,level.getGameTime()));
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->useWorld(null));
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            useWorld(client.level);
            if(world!=null)ACTIONS.entrySet().removeIf(entry->{
                var entity=world.getEntity(entry.getKey());
                // Tracking state can arrive just before the avatar's spawn packet.
                return entity==null?world.getGameTime()-entry.getValue().received>20
                        :!(entity instanceof Player player)||!HeirloomCombat.wielding(player,Weapon.WRAITH_KUNAI);
            });
        });
    }

    public static void start(String clip){
        start(clip,0);
    }
    public static void start(String clip,float offset){
        if(KunaiNetwork.validClip(clip))send(KunaiNetwork.START,clip,offset);
    }
    public static void release(){send(KunaiNetwork.RELEASE,"",0);}
    public static void clear(){send(KunaiNetwork.CLEAR,"",0);}

    static void demonstrate(Player player,Action action,int variant,long started){
        if(!(player.level() instanceof ClientLevel level))return;
        useWorld(level);
        Sample entry=view(player,0).sample();
        Clip requested=clip(KunaiHands.demoTrack(action,variant));
        long released=requested.loop()?started+(long)Math.ceil(requested.duration()*20f):-1;
        ACTIONS.put(player.getId(),new Playback(requested,started,released,0,entry,level.getGameTime()));
    }

    private static void send(int kind,String clip,float offset){
        var mc=Minecraft.getInstance();
        if(mc.player!=null&&mc.getConnection()!=null&&ClientPlayNetworking.canSend(KunaiNetwork.Request.TYPE))
            ClientPlayNetworking.send(new KunaiNetwork.Request(kind,clip,offset));
    }

    static View view(Player player,float partial){
        if(!(player.level() instanceof ClientLevel level))throw new IllegalArgumentException("Client Kunai view");
        useWorld(level);
        if(player instanceof LocalPlayer local){
            View current=KunaiHands.localView(local,partial);
            if(current!=null)return current;
        }
        Clip carry=clip(carryName(player));
        float clock=(level.getGameTime()+partial)*.05f;
        Sample resting=carry.sample(clock);
        Playback action=ACTIONS.get(player.getId());
        if(action==null)return new View(resting,null,0);
        float age=Math.max(0,(level.getGameTime()-action.started+partial)*.05f);
        float end=action.released<0?action.clip.duration():(action.released-action.started)*.05f;
        boolean looping=action.clip.loop()&&action.released<0;
        float presentationEnd=action.clip.name().equals("inspect_insignia")
                ?KunaiNetwork.presentationDuration(action.clip.name()):end;
        if(!looping&&age>=presentationEnd+.14f){
            ACTIONS.remove(player.getId());return new View(resting,null,0);
        }
        float time=(action.released<0?age:Math.min(age,end))+action.offset;
        Sample pose=action.clip.sample(time);
        float entrance=action.clip.name().startsWith("inspect")?.10f:.075f;
        if(action.entry!=null&&age<entrance)pose=action.entry.mix(pose,smooth(age/entrance));
        if(!looping&&age>end)pose=pose.mix(resting,smooth((age-end)/.14f));
        return new View(pose,action.clip,time);
    }

    private static String carryName(Player player){
        if(player.isFallFlying())return "idle_airsprint";
        if(!player.onGround()&&player.fallDistance>0)return "idle_air";
        if(player.isCrouching())return Math.hypot(player.getX()-player.xo,player.getZ()-player.zo)>.24
                ?"sprintslide":"crouch";
        return player.isSprinting()?"sprint":"idle";
    }

    private static float smooth(float value){float t=Math.clamp(value,0,1);return t*t*(3-2*t);}
    private static void useWorld(ClientLevel level){
        if(world!=level){world=level;ACTIONS.clear();}
    }
    private KunaiRemoteActions(){}
}
