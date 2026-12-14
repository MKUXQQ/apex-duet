package dev.apexduet.client;

import dev.apexduet.hero.ApexAudio;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

/** Client-side, entity-following Zipline loop controlled by the server ride state. */
public final class PathfinderAudioClient {
    private static final Map<Integer, ZiplineLoop> ZIPLINE_LOOPS = new HashMap<>();
    private static final Map<Integer, Long> PENDING_ZIPLINE_LOOPS = new HashMap<>();
    private static final long PENDING_TTL_NANOS = 2_000_000_000L;
    private static boolean tickRegistered;
    private static ClientLevel world;

    public static void startZiplineLoop(int entityId) {
        ensureTick();
        Minecraft mc = Minecraft.getInstance();
        syncWorld(mc);
        if (mc.level == null) {
            PENDING_ZIPLINE_LOOPS.put(entityId, System.nanoTime() + PENDING_TTL_NANOS);
            return;
        }
        Entity entity = mc.level.getEntity(entityId);
        SoundEvent sound = ApexAudio.get("pathfinder.zipline.loop");
        if (entity == null) {
            PENDING_ZIPLINE_LOOPS.put(entityId, System.nanoTime() + PENDING_TTL_NANOS);
            return;
        }
        PENDING_ZIPLINE_LOOPS.remove(entityId);
        if (sound == null) return;
        ZiplineLoop current = ZIPLINE_LOOPS.get(entityId);
        if (current != null && !current.isStopped()) return;
        ZiplineLoop loop = new ZiplineLoop(entityId, mc.level, entity, sound);
        ZIPLINE_LOOPS.put(entityId, loop);
        mc.getSoundManager().play(loop);
    }

    public static void stopZiplineLoop(int entityId) {
        PENDING_ZIPLINE_LOOPS.remove(entityId);
        ZiplineLoop loop = ZIPLINE_LOOPS.remove(entityId);
        if (loop != null) Minecraft.getInstance().getSoundManager().stop(loop);
    }

    public static void stopAll() {
        Minecraft mc = Minecraft.getInstance();
        ZIPLINE_LOOPS.values().forEach(mc.getSoundManager()::stop);
        ZIPLINE_LOOPS.clear();
        PENDING_ZIPLINE_LOOPS.clear();
    }

    private static void ensureTick() {
        if (tickRegistered) return;
        tickRegistered = true;
        ClientTickEvents.END_CLIENT_TICK.register(PathfinderAudioClient::tick);
    }

    private static void tick(Minecraft mc) {
        syncWorld(mc);
        long now = System.nanoTime();
        for (var entry : new ArrayList<>(PENDING_ZIPLINE_LOOPS.entrySet())) {
            int entityId = entry.getKey();
            if (now >= entry.getValue()) {
                PENDING_ZIPLINE_LOOPS.remove(entityId);
                continue;
            }
            Entity entity = mc.level == null ? null : mc.level.getEntity(entityId);
            if (entity != null && entity.isAlive()) {
                PENDING_ZIPLINE_LOOPS.remove(entityId);
                startZiplineLoop(entityId);
            }
        }
    }

    private static void syncWorld(Minecraft mc) {
        if (world == mc.level) return;
        if (world != null) stopAll();
        world = mc.level;
    }

    private static final class ZiplineLoop extends AbstractTickableSoundInstance {
        private final int entityId;
        private final ClientLevel level;

        ZiplineLoop(int entityId, ClientLevel level, Entity entity, SoundEvent sound) {
            super(sound, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.entityId = entityId;
            this.level = level;
            this.looping = true;
            this.delay = 0;
            this.volume = .7f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            follow(entity);
        }

        @Override public void tick() {
            Minecraft mc = Minecraft.getInstance();
            Entity entity = mc.level == level ? level.getEntity(entityId) : null;
            if (entity == null || !entity.isAlive()) {
                stop();
                ZIPLINE_LOOPS.remove(entityId, this);
                return;
            }
            follow(entity);
        }

        private void follow(Entity entity) {
            this.x = entity.getX();
            this.y = entity.getY() + entity.getBbHeight() * .5;
            this.z = entity.getZ();
        }
    }

    private PathfinderAudioClient() {}
}
