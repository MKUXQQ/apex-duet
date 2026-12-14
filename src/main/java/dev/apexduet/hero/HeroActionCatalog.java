package dev.apexduet.hero;

import dev.apexduet.Duet;
import java.util.function.Supplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Stable command and network identifiers for server-triggered third-person demonstrations. */
public final class HeroActionCatalog {
    public enum Weapon {
        DUET("twin_blades", () -> Duet.BLADES, true),
        FOX_BLADES("fox_blades", () -> Duet.FOX_BLADES, true),
        GRAND_SLAM("grand_slam", () -> Duet.GRAND_SLAM, false),
        BUTTERFLY_KNIFE("butterfly_knife", () -> Duet.BUTTERFLY_KNIFE, false),
        DORSAL_DAGGER("dorsal_dagger", () -> Duet.DORSAL_DAGGER, false),
        RAPTOR_CLAW("raptor_claw", () -> Duet.RAPTOR_CLAW, false),
        SERPENT_STING("serpent_sting", () -> Duet.SERPENT_STING, false),
        WRAITH_KUNAI("wraith_kunai", () -> Duet.WRAITH_KUNAI, false),
        PRISM_KUNAI("prism_kunai", () -> Duet.PRISM_KUNAI, false),
        GREATSWORD("greatsword", () -> Duet.GREATSWORD, false),
        RAIKIRI("raikiri", () -> Duet.RAIKIRI, false),
        SHADOW_HOOK("shadow_hook", () -> Duet.SHADOW_HOOK, false);

        private final String id;
        private final Supplier<Item> item;
        private final boolean dual;

        Weapon(String id, Supplier<Item> item, boolean dual) {
            this.id = id;
            this.item = item;
            this.dual = dual;
        }

        public String id() { return id; }
        public boolean dual() { return dual; }
        private static final boolean SWORD_ART = asset("geometry/greatsword.bin") && asset("textures/item/greatsword.png")
                && asset("items/greatsword.json") && asset("models/item/greatsword.json");
        private static final boolean RAIKIRI_ART = asset("geometry/raikiri.bin") && asset("geometry/raikiri_sheath.bin")
                && asset("textures/item/raikiri.png") && asset("items/raikiri.json") && asset("models/item/raikiri.json");
        private static final boolean PRISM_ART = asset("geometry/prism_kunai.bin") && asset("textures/item/prism_kunai.png")
                && asset("items/prism_kunai.json") && asset("models/item/prism_kunai.json");
        private static final boolean SHADOW_HOOK_ART = asset("geometry/shadow_hook.bin") && asset("textures/item/shadow_hook.png")
                && asset("items/shadow_hook.json") && asset("models/item/shadow_hook.json")
                && asset("textures/effect/shadow_hook.png") && asset("shaders/core/shadow_hook.fsh")
                && asset("shaders/core/shadow_hook_fx.fsh");
        private static boolean asset(String path) {
            return Weapon.class.getResource("/assets/apexduet/" + path) != null;
        }
        public boolean available() {
            if (this == GREATSWORD) return SWORD_ART;
            if (this == RAIKIRI) return RAIKIRI_ART;
            if (this == SHADOW_HOOK) return SHADOW_HOOK_ART;
            return this != PRISM_KUNAI || PRISM_ART;
        }
        public boolean matches(ItemStack stack) { return available() && stack.is(item.get()); }

        public static Weapon byId(String id) {
            for (Weapon weapon : values()) if (weapon.id.equals(id)) return weapon;
            return null;
        }
    }

    public enum Action {
        FIRST_DRAW("first_draw", 80),
        DRAW("draw", 24),
        INSPECT("inspect", 36),
        ATTACK("attack", 14),
        KICK("kick", 30),
        HEAVY("heavy", 30),
        SPECIAL("special", 60),
        SPIN("spin", 40),
        SHEATHE("sheathe", 24);

        private final String id;
        private final int durationTicks;

        Action(String id, int durationTicks) {
            this.id = id;
            this.durationTicks = durationTicks;
        }

        public String id() { return id; }
        public int durationTicks() { return durationTicks; }

        public static Action byId(String id) {
            for (Action action : values()) if (action.id.equals(id)) return action;
            return null;
        }
    }

    /** Counts describe existing animation tracks; unsupported actions never enter the command tree. */
    public static int variants(Weapon weapon, Action action) {
        return switch (weapon) {
            case DUET -> switch(action) {
                case DRAW -> 9; case FIRST_DRAW, KICK -> 1; case INSPECT, ATTACK -> 10;
                case SPECIAL -> 9; case SPIN -> 3; default -> 0;
            };
            case FOX_BLADES -> switch(action) {
                case DRAW -> 2; case ATTACK -> 3; case FIRST_DRAW, INSPECT, HEAVY, SPECIAL, SHEATHE -> 1;
                default -> 0;
            };
            case GRAND_SLAM -> switch(action) {
                case DRAW -> 11; case INSPECT -> 6; case ATTACK -> 12;
                case FIRST_DRAW, KICK, SHEATHE -> 1; default -> 0;
            };
            case BUTTERFLY_KNIFE -> switch(action) {
                case DRAW, FIRST_DRAW, ATTACK -> 1; case INSPECT -> 2; default -> 0;
            };
            case DORSAL_DAGGER -> switch(action) {
                case DRAW, ATTACK -> 9; case INSPECT -> 3; case SPIN -> 2;
                case FIRST_DRAW, KICK, SHEATHE -> 1; default -> 0;
            };
            case RAPTOR_CLAW -> switch(action) {
                case DRAW -> 14; case INSPECT -> 6; case ATTACK -> 12;
                case FIRST_DRAW, KICK, SPECIAL, SPIN, SHEATHE -> 1; default -> 0;
            };
            case SERPENT_STING -> switch(action) {
                case DRAW -> 9; case INSPECT -> 4; case ATTACK -> 11; case SPIN -> 2;
                case FIRST_DRAW, KICK, SHEATHE -> 1; default -> 0;
            };
            case WRAITH_KUNAI -> switch(action) {
                case DRAW, ATTACK -> 8; case INSPECT -> 6; case SHEATHE -> 2;
                case FIRST_DRAW, KICK, SPECIAL, SPIN -> 1; default -> 0;
            };
            case GREATSWORD -> switch(action) {
                case DRAW -> 9; case INSPECT -> 2; case ATTACK -> 10;
                case FIRST_DRAW, SPIN, SHEATHE -> 1; default -> 0;
            };
            case PRISM_KUNAI -> switch(action) {
                case INSPECT -> 3; case ATTACK -> 2;
                case FIRST_DRAW, DRAW, HEAVY, SPIN, SHEATHE -> 1; default -> 0;
            };
            case RAIKIRI, SHADOW_HOOK -> switch(action) {
                case ATTACK -> 3;
                case FIRST_DRAW, DRAW, INSPECT, HEAVY, SPIN, SHEATHE -> 1; default -> 0;
            };
        };
    }

    public static boolean validVariant(Weapon weapon, Action action, int variant) {
        return variant >= 0 && variant < variants(weapon, action);
    }

    private HeroActionCatalog() {}
}
