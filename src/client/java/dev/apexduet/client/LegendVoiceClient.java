package dev.apexduet.client;

import dev.apexduet.hero.ApexAudio;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;

/** Plays official legend dialogue only on the selected legend's owning client. */
final class LegendVoiceClient {
    private static final long VOICE_GAP_TICKS = 20L * 20L;
    private static final long OCTANE_GAP_TICKS = 10L * 20L;
    private static final Random RANDOM = new Random();
    private static final Map<Integer, VoicePool> POOLS = pools();

    private static ClientLevel level;
    private static int selectedHero = HeroState.NONE;
    private static long activeTicks, nextVoiceAt;
    private static SoundInstance activeVoice;
    private static long activeVoiceStartedAt;
    private static boolean actionVoice;

    private static Map<Integer, VoicePool> pools() {
        var pools = new HashMap<Integer, VoicePool>();
        pools.put(HeroState.OCTANE, new VoicePool("octane"));
        pools.put(HeroState.MAGGIE, new VoicePool("maggie"));
        pools.put(HeroState.VANTAGE, new VoicePool("vantage"));
        pools.put(HeroState.PATHFINDER, new VoicePool("pathfinder"));
        return Map.copyOf(pools);
    }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(LegendVoiceClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            stop(mc);
            level = null;
            selectedHero = HeroState.NONE;
            nextVoiceAt = activeTicks + VOICE_GAP_TICKS;
        });
    }

    static void heroSelected(Minecraft mc, int hero) {
        if (hero == selectedHero) return;
        stop(mc);
        selectedHero = hero;
        nextVoiceAt = activeTicks + gapTicks(hero);
    }

    static void playAbility(Minecraft mc, int hero, boolean ultimate) {
        if (!canSpeak(mc, hero)) return;
        if (selectedHero != hero) heroSelected(mc, hero);
        stop(mc);
        var event = ApexAudio.get("voice." + POOLS.get(hero).key + (ultimate ? ".super" : ".tactical"));
        play(mc, event, true);
    }

    static void playKnifeInspect(Minecraft mc) {
        if (!canSpeak(mc, HeroState.OCTANE)) return;
        if (selectedHero != HeroState.OCTANE) heroSelected(mc, HeroState.OCTANE);
        if (actionVoice && activeVoice != null) return;
        stop(mc);
        play(mc, ApexAudio.get("voice.octane.knife_inspect"), true);
    }

    private static boolean canSpeak(Minecraft mc, int hero) {
        return mc.player != null && mc.level != null && mc.player.isAlive() && !mc.player.isSpectator()
                && inGame(mc) && POOLS.containsKey(hero) && Heroes.state(mc.player).legend() == hero;
    }

    private static long gapTicks(int hero) {
        return hero == HeroState.OCTANE ? OCTANE_GAP_TICKS : VOICE_GAP_TICKS;
    }

    private static void tick(Minecraft mc) {
        if (mc.level != level) {
            stop(mc);
            level = mc.level;
            selectedHero = HeroState.NONE;
            nextVoiceAt = activeTicks + VOICE_GAP_TICKS;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            stop(mc);
            return;
        }

        int hero = Heroes.state(player).legend();
        if (hero != selectedHero) heroSelected(mc, hero);
        if (!POOLS.containsKey(hero) || !player.isAlive() || player.isSpectator() || !inGame(mc)) {
            if (activeVoice != null) {
                stop(mc);
                nextVoiceAt = activeTicks + gapTicks(hero);
            }
            return;
        }

        activeTicks++;
        if (activeVoice != null) {
            if (activeTicks <= activeVoiceStartedAt + 2 || mc.getSoundManager().isActive(activeVoice)) return;
            activeVoice = null;
            actionVoice = false;
            if (hero != HeroState.OCTANE) nextVoiceAt = activeTicks + VOICE_GAP_TICKS;
        }
        if (activeTicks < nextVoiceAt) return;

        VoicePool pool = POOLS.get(hero);
        int index = pool.next(RANDOM);
        var event = ApexAudio.get("voice." + pool.key + ".quip_" + String.format("%02d", index));
        if (!play(mc, event, false)) nextVoiceAt = activeTicks + 20;
    }

    private static boolean inGame(Minecraft mc) {
        return !mc.isPaused() && mc.gui.screen() == null && mc.gui.overlay() == null;
    }

    private static boolean play(Minecraft mc, SoundEvent event, boolean isAction) {
        if (event == null) return false;
        activeVoice = SimpleSoundInstance.forUI(event, 1f, 1f);
        activeVoiceStartedAt = activeTicks;
        actionVoice = isAction;
        nextVoiceAt = activeTicks + gapTicks(selectedHero);
        mc.getSoundManager().play(activeVoice);
        return true;
    }

    private static void stop(Minecraft mc) {
        if (activeVoice != null) mc.getSoundManager().stop(activeVoice);
        activeVoice = null;
        activeVoiceStartedAt = 0;
        actionVoice = false;
    }

    private static final class VoicePool {
        final String key;
        final int size;
        final List<Integer> remaining = new ArrayList<>();
        int last = -1;

        VoicePool(String key) {
            this.key = key;
            this.size = ApexAudio.voiceQuipCount(key);
        }

        int next(Random random) {
            if (remaining.isEmpty()) {
                for (int i = 1; i <= size; i++) remaining.add(i);
                Collections.shuffle(remaining, random);
                if (remaining.size() > 1 && remaining.getFirst() == last)
                    Collections.swap(remaining, 0, 1);
            }
            last = remaining.removeFirst();
            return last;
        }
    }

    private LegendVoiceClient() {}
}
