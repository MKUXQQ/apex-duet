package dev.apexduet;

import net.fabricmc.api.ModInitializer;
import dev.apexduet.hero.HeroItems;
import dev.apexduet.hero.Heroes;
import dev.apexduet.hero.ApexAudio;
import dev.apexduet.hero.ApexCommands;
import dev.apexduet.hero.SupplyReserve;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ToolMaterial;

public final class Duet implements ModInitializer {
    public static final String MOD_ID = "apexduet";
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }
    public static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, id("twin_blades"));
    public static final ResourceKey<Item> FOX_BLADES_KEY = ResourceKey.create(Registries.ITEM, id("fox_blades"));
    public static final Item FOX_BLADES = new Item(new Item.Properties().setId(FOX_BLADES_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> GRAND_SLAM_KEY = ResourceKey.create(Registries.ITEM, id("grand_slam"));
    public static final ResourceKey<Item> BUTTERFLY_KNIFE_KEY = ResourceKey.create(Registries.ITEM, id("butterfly_knife"));
    public static final Item BUTTERFLY_KNIFE = new Item(new Item.Properties().setId(BUTTERFLY_KNIFE_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> DORSAL_DAGGER_KEY = ResourceKey.create(Registries.ITEM, id("dorsal_dagger"));
    public static final Item DORSAL_DAGGER = new Item(new Item.Properties().setId(DORSAL_DAGGER_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> RAPTOR_CLAW_KEY = ResourceKey.create(Registries.ITEM, id("raptor_claw"));
    public static final Item RAPTOR_CLAW = new Item(new Item.Properties().setId(RAPTOR_CLAW_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> SERPENT_STING_KEY = ResourceKey.create(Registries.ITEM, id("serpent_sting"));
    public static final Item SERPENT_STING = new Item(new Item.Properties().setId(SERPENT_STING_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> WRAITH_KUNAI_KEY = ResourceKey.create(Registries.ITEM, id("wraith_kunai"));
    public static final Item WRAITH_KUNAI = new Item(new Item.Properties().setId(WRAITH_KUNAI_KEY)
            .stacksTo(1).attributes(dev.apexduet.hero.HeirloomDamage.attributes()));
    public static final ResourceKey<Item> PRISM_KUNAI_KEY = ResourceKey.create(Registries.ITEM, id("prism_kunai"));
    public static final Item PRISM_KUNAI = dev.apexduet.hero.HeroActionCatalog.Weapon.PRISM_KUNAI.available()
            ? new Item(new Item.Properties().setId(PRISM_KUNAI_KEY).stacksTo(1)
                    .attributes(dev.apexduet.hero.HeirloomDamage.attributes())) : null;
    public static final ResourceKey<Item> GREATSWORD_KEY = ResourceKey.create(Registries.ITEM, id("greatsword"));
    public static final Item GREATSWORD = dev.apexduet.hero.HeroActionCatalog.Weapon.GREATSWORD.available()
            ? new Item(new Item.Properties().setId(GREATSWORD_KEY).stacksTo(1)
                    .attributes(dev.apexduet.hero.HeirloomDamage.attributes())) : null;
    public static final ResourceKey<Item> RAIKIRI_KEY = ResourceKey.create(Registries.ITEM, id("raikiri"));
    public static final Item RAIKIRI = dev.apexduet.hero.HeroActionCatalog.Weapon.RAIKIRI.available()
            ? new Item(new Item.Properties().setId(RAIKIRI_KEY).stacksTo(1)
                    .attributes(dev.apexduet.hero.HeirloomDamage.attributes())) : null;
    public static final ResourceKey<Item> SHADOW_HOOK_KEY = ResourceKey.create(Registries.ITEM, id("shadow_hook"));
    public static final Item SHADOW_HOOK = dev.apexduet.hero.HeroActionCatalog.Weapon.SHADOW_HOOK.available()
            ? new Item(new Item.Properties().setId(SHADOW_HOOK_KEY).stacksTo(1)
                    .attributes(dev.apexduet.hero.HeirloomDamage.attributes())) : null;
    public static final ResourceKey<CreativeModeTab> TAB_KEY =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("apex"));
    public static final Item BLADES = new Item(new Item.Properties().setId(KEY).stacksTo(1)
            .sword(ToolMaterial.IRON, dev.apexduet.hero.HeirloomDamage.HIT - 1 - ToolMaterial.IRON.attackDamageBonus(), -1.6f));
    public static final Item GRAND_SLAM = new Item(new Item.Properties().setId(GRAND_SLAM_KEY).stacksTo(1)
            .attributes(dev.apexduet.hero.HeirloomDamage.attributes()));

    @Override public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, KEY, BLADES);
        Registry.register(BuiltInRegistries.ITEM, FOX_BLADES_KEY, FOX_BLADES);
        Registry.register(BuiltInRegistries.ITEM, GRAND_SLAM_KEY, GRAND_SLAM);
        Registry.register(BuiltInRegistries.ITEM, BUTTERFLY_KNIFE_KEY, BUTTERFLY_KNIFE);
        Registry.register(BuiltInRegistries.ITEM, DORSAL_DAGGER_KEY, DORSAL_DAGGER);
        Registry.register(BuiltInRegistries.ITEM, RAPTOR_CLAW_KEY, RAPTOR_CLAW);
        Registry.register(BuiltInRegistries.ITEM, SERPENT_STING_KEY, SERPENT_STING);
        Registry.register(BuiltInRegistries.ITEM, WRAITH_KUNAI_KEY, WRAITH_KUNAI);
        if (PRISM_KUNAI != null) Registry.register(BuiltInRegistries.ITEM, PRISM_KUNAI_KEY, PRISM_KUNAI);
        if (GREATSWORD != null) Registry.register(BuiltInRegistries.ITEM, GREATSWORD_KEY, GREATSWORD);
        if (RAIKIRI != null) Registry.register(BuiltInRegistries.ITEM, RAIKIRI_KEY, RAIKIRI);
        if (SHADOW_HOOK != null) Registry.register(BuiltInRegistries.ITEM, SHADOW_HOOK_KEY, SHADOW_HOOK);
        HeroItems.register();
        ApexAudio.register();
        Heroes.init();
        SupplyReserve.init();
        ApexCommands.init();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, TAB_KEY,
                CreativeModeTab.builder(CreativeModeTab.Row.TOP, 7)
                        .title(Component.translatable("itemGroup.apexduet.apex"))
                        .icon(() -> new ItemStack(BLADES))
                        .build());
        CreativeModeTabEvents.modifyOutputEvent(TAB_KEY).register(output -> {
            output.accept(BLADES);
            output.accept(FOX_BLADES);
            output.accept(GRAND_SLAM);
            output.accept(BUTTERFLY_KNIFE);
            output.accept(DORSAL_DAGGER);
            output.accept(RAPTOR_CLAW);
            output.accept(SERPENT_STING);
            output.accept(WRAITH_KUNAI);
            if (PRISM_KUNAI != null) output.accept(PRISM_KUNAI);
            if (GREATSWORD != null) output.accept(GREATSWORD);
            if (RAIKIRI != null) output.accept(RAIKIRI);
            if (SHADOW_HOOK != null) output.accept(SHADOW_HOOK);
            output.accept(HeroItems.TERMINAL);
            output.accept(HeroItems.CELL);
            output.accept(HeroItems.BATTERY);
            output.accept(HeroItems.SYRINGE);
            output.accept(HeroItems.MED_KIT);
        });
    }
}
