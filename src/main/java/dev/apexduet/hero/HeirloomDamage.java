package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemAttributeModifiers;

public final class HeirloomDamage {
    public static final float HIT = 10f;

    public static ItemAttributeModifiers attributes() {
        return ItemAttributeModifiers.builder().add(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, HIT - 1, AttributeModifier.Operation.ADD_VALUE),
                EquipmentSlotGroup.MAINHAND).build();
    }

    public static boolean wielded(Player player) {
        var held = player.getMainHandItem();
        return held.is(Duet.GRAND_SLAM) || held.is(Duet.BLADES) || held.is(Duet.FOX_BLADES)
                || held.is(Duet.BUTTERFLY_KNIFE) || held.is(Duet.DORSAL_DAGGER) || held.is(Duet.RAPTOR_CLAW)
                || held.is(Duet.SERPENT_STING) || held.is(Duet.WRAITH_KUNAI) || HeroActionCatalog.Weapon.PRISM_KUNAI.matches(held)
                || HeroActionCatalog.Weapon.GREATSWORD.matches(held) || HeroActionCatalog.Weapon.RAIKIRI.matches(held)
                || HeroActionCatalog.Weapon.SHADOW_HOOK.matches(held)
                || ButterflyKnife.held(player);
    }

    private HeirloomDamage() {}
}
