package dev.apexduet.hero;

import dev.apexduet.Duet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

public final class ApexAudio {
    private static final Map<String,SoundEvent> EVENTS=new HashMap<>();

    public static void register() {
        VantageAudio.register();
        OctaneAudio.register();
        for (String key : new String[]{"maggie.select","maggie.drill.fire","maggie.drill.impact","maggie.drill.burn",
                "maggie.ball.throw","maggie.ball.bounce","maggie.ball.explode","maggie.pad.boost",
                "supply.shield_cell","supply.shield_battery","supply.syringe","supply.med_kit"}) {
            var id=Duet.id(key);
            EVENTS.put(key,Registry.register(BuiltInRegistries.SOUND_EVENT,id,SoundEvent.createVariableRangeEvent(id)));
        }
        for (String hero : new String[]{"octane", "maggie", "vantage"}) {
            int count = voiceQuipCount(hero);
            for (int i = 1; i <= count; i++) registerVoice("voice." + hero + ".quip_" + String.format("%02d", i));
            registerVoice("voice." + hero + ".tactical");
            registerVoice("voice." + hero + ".super");
        }
        registerVoice("voice.octane.knife_inspect");
    }

    public static int voiceQuipCount(String hero) {
        return switch (hero) {
            case "octane" -> 21;
            case "maggie" -> 14;
            case "vantage" -> 9;
            default -> throw new IllegalArgumentException("Unknown legend: " + hero);
        };
    }

    private static void registerVoice(String key) {
        var id = Duet.id(key);
        EVENTS.put(key, Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id)));
    }

    public static SoundEvent get(String key) { return EVENTS.get(key); }

    public static void at(ServerLevel level, Vec3 pos, String key, float volume, float pitch) {
        level.playSound(null,pos.x,pos.y,pos.z,get(key),SoundSource.PLAYERS,volume,pitch);
    }

    private ApexAudio() {}
}
