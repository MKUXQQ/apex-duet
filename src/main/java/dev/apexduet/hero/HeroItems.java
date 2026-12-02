package dev.apexduet.hero;

import dev.apexduet.Duet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import java.util.function.Function;

public final class HeroItems {
    public static final Item TERMINAL = item("hero_terminal", Terminal::new);
    public static final Item CELL = supply(SupplyItem.Kind.SHIELD_CELL);
    public static final Item BATTERY = supply(SupplyItem.Kind.SHIELD_BATTERY);
    public static final Item SYRINGE = supply(SupplyItem.Kind.SYRINGE);
    public static final Item MED_KIT = supply(SupplyItem.Kind.MED_KIT);
    public static final Item DRILL = item("riot_drill", Item::new);
    public static final Item BALL = item("wrecking_ball", Item::new);
    public static final Item ECHO = item("vantage_echo", Item::new);
    public static final Item RIFLE = item("vantage_rifle", Item::new);
    public static final Item OCTANE_PAD = item("octane_launch_pad", Item::new);
    static final Item FIELD = item("maggie_field", Item::new);

    private static Item item(String path, Function<Item.Properties,Item> factory) {
        var key = ResourceKey.create(Registries.ITEM, Duet.id(path));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key).stacksTo(1)));
    }
    private static Item supply(SupplyItem.Kind kind) {
        return item(kind.path, props -> new SupplyItem(props.stacksTo(SupplyItem.STACK_LIMIT), kind));
    }
    public static Item supplyItem(SupplyItem.Kind kind) {
        return switch (kind) {
            case SHIELD_CELL -> CELL;
            case SHIELD_BATTERY -> BATTERY;
            case SYRINGE -> SYRINGE;
            case MED_KIT -> MED_KIT;
        };
    }
    public static void register() {}
    private static final class Terminal extends Item {
        Terminal(Properties props) { super(props); }
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer server) HeroNetwork.tell(server, HeroNetwork.OPEN, 0);
            return InteractionResult.SUCCESS;
        }
    }
    private HeroItems() {}
}
