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
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath("apexduet", path); }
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
            output.accept(HeroItems.TERMINAL);
            output.accept(HeroItems.CELL);
            output.accept(HeroItems.BATTERY);
            output.accept(HeroItems.SYRINGE);
            output.accept(HeroItems.MED_KIT);
        });
    }
}
