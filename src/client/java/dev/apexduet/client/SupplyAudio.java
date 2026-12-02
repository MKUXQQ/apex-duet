package dev.apexduet.client;

import dev.apexduet.Duet;
import dev.apexduet.hero.SupplyItem.Kind;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;

public final class SupplyAudio {
    private static final Map<AbstractClientPlayer, Playing> ACTIVE = new HashMap<>();
    private static boolean initialized;
    private static ClientLevel world;
    private static final class Playing {
        final Kind kind;
        final InteractionHand hand;
        final SoundInstance sound;
        int remaining;
        long seen;
        Playing(Kind kind, InteractionHand hand, SoundInstance sound) {
            this.kind=kind; this.hand=hand; this.sound=sound;
        }
    }

    public static void init() {
        if (initialized) return;
        initialized=true;
        ClientTickEvents.END_CLIENT_TICK.register(SupplyAudio::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> clear(mc));
    }

    private static void clear(Minecraft mc) {
        for (var p : ACTIVE.values()) mc.getSoundManager().stop(p.sound);
        ACTIVE.clear();
        world=null;
    }

    private static void tick(Minecraft mc) {
        if (mc.level!=world) { clear(mc); world=mc.level; }
        if (world==null || mc.isPaused()) return;
        long now=world.getGameTime();
        for (AbstractClientPlayer player : world.players()) {
            var use=SupplyReserveClient.view(player,0);
            if (use==null) continue;
            var kind=use.kind();
            int remaining=kind.ticks-(int)use.ticks();
            var hand=use.hand();
            var p=ACTIVE.get(player);
            if (p==null || p.kind!=kind || p.hand!=hand || remaining>p.remaining+1) {
                if (p!=null) mc.getSoundManager().stop(p.sound);
                var id=Duet.id("supply."+kind.path);
                SoundInstance sound=player==mc.player ?
                        new SimpleSoundInstance(id,SoundSource.PLAYERS,.88f,1,SoundInstance.createUnseededRandom(),
                                false,0,SoundInstance.Attenuation.NONE,0,0,0,true) :
                        new EntityBoundSoundInstance(SoundEvent.createVariableRangeEvent(id),
                                SoundSource.PLAYERS,.75f,1,player,player.getRandom().nextLong());
                p=new Playing(kind,hand,sound);
                ACTIVE.put(player,p);
                mc.getSoundManager().play(sound);
            }
            p.remaining=remaining; p.seen=now;
        }
        ACTIVE.values().removeIf(p -> {
            if (p.seen==now) return false;
            // A completed short release cue may ring out. Interrupted playback stops at once.
            if (p.remaining>1) mc.getSoundManager().stop(p.sound);
            return true;
        });
    }

    private SupplyAudio() {}
}
