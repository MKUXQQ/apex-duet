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
                "prism_kunai.draw","prism_kunai.inspect","prism_kunai.spin",
                "prism_kunai.catch","prism_kunai.sweep","prism_kunai.return",
                "raikiri.draw","raikiri.inspect","raikiri.spin","raikiri.slash","raikiri.return","raikiri.diagonal","raikiri.heavy",
                "shadow_hook.draw","shadow_hook.inspect","shadow_hook.spin","shadow_hook.slash","shadow_hook.return","shadow_hook.rise","shadow_hook.heavy",
                "greatsword.first_draw","greatsword.draw","greatsword.draw_3","greatsword.draw_4",
                "greatsword.draw_5","greatsword.draw_6","greatsword.draw_7","greatsword.draw_8","greatsword.draw_9",
                "greatsword.inspect","greatsword.inspect_2","greatsword.slash","greatsword.return","greatsword.spin",
                "greatsword.attack_3","greatsword.attack_4","greatsword.attack_5","greatsword.attack_6",
                "greatsword.attack_7","greatsword.attack_8","greatsword.attack_9","greatsword.attack_10",
                "maggie.ball.throw","maggie.ball.bounce","maggie.ball.explode","maggie.pad.boost",
                "supply.shield_cell","supply.shield_battery","supply.syringe","supply.med_kit",
                "pathfinder.grapple.fire","pathfinder.grapple.reset","pathfinder.grapple.retract",
                "pathfinder.grapple.swing","pathfinder.grapple.traverse",
                "pathfinder.zipline.cable_extension","pathfinder.zipline.cable_tension","pathfinder.zipline.deploy",
                "pathfinder.zipline.expand","pathfinder.zipline.attach","pathfinder.zipline.loop","pathfinder.zipline.detach"}) {
            var id=Duet.id(key);
            EVENTS.put(key,Registry.register(BuiltInRegistries.SOUND_EVENT,id,SoundEvent.createVariableRangeEvent(id)));
        }
        for (String hero : new String[]{"octane", "maggie", "vantage", "pathfinder"}) {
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
            case "pathfinder" -> 8;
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
