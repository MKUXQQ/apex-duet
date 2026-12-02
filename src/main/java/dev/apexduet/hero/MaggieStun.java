package dev.apexduet.hero;

import dev.apexduet.Duet;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

public final class MaggieStun {
    public static final int TICKS = 100;
    public static final Holder<MobEffect> EFFECT = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT,
            Duet.id("concussion"), new Concussion());
    private static final Map<Holder<Attribute>,Identifier> LEGACY_LOCKS=Map.of(
            Attributes.MOVEMENT_SPEED,Duet.id("concussed_walk"),Attributes.FLYING_SPEED,Duet.id("concussed_flight"),
            Attributes.JUMP_STRENGTH,Duet.id("concussed_jump"),Attributes.BLOCK_BREAK_SPEED,Duet.id("concussed_mine"));

    private static final class Concussion extends MobEffect {
        Concussion() {
            super(MobEffectCategory.HARMFUL, 0x66818c);
            addAttributeModifier(Attributes.MOVEMENT_SPEED, Duet.id("shockwave_footing"), -.40,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            addAttributeModifier(Attributes.FLYING_SPEED, Duet.id("shockwave_wings"), -.30,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        }
    }

    static void init() {
        // Mob-effect attribute modifiers were persisted on entities saved during a concussion in 2.1.
        ServerEntityEvents.ENTITY_LOAD.register((entity,level)->{
            if (!(entity instanceof LivingEntity living)) return;
            var attributes=living.getAttributes();
            LEGACY_LOCKS.forEach((key,id)->{
                if (attributes.hasModifier(key,id)) attributes.getInstance(key).removeModifier(id);
            });
        });
    }

    static void apply(LivingEntity target, ServerPlayer source) {
        if (!active(target)) target.addEffect(new MobEffectInstance(EFFECT,TICKS,0,false,false,false),source);
    }

    public static boolean active(LivingEntity target) { return target != null && target.hasEffect(EFFECT); }

    private MaggieStun() {}
}
