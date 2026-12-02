package dev.apexduet.hero;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaczBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("apexduet/TaCZ");
    private static final TagKey<Item> SHOTGUNS = itemTag("shotguns");
    private static final TagKey<Item> SMGS = itemTag("smgs");
    private static final TagKey<Item> PISTOLS = itemTag("pistols");
    private static final Identifier WEIGHT = Identifier.fromNamespaceAndPath("tacz", "weight_speed_modifier");
    private static final Identifier EXTRA = Identifier.fromNamespaceAndPath("tacz", "extra_gun_speed_modifier");
    private static final Identifier PASSIVE = Identifier.fromNamespaceAndPath("apexduet", "warlords_ire");
    private static final Guns GUNS = loadGuns();
    private static final CarrySpeed CARRY = GUNS == null ? null : loadCarry();
    private static boolean lookupErrorReported;

    private TaczBridge() {}

    public static boolean fastWeapon(ItemStack stack, boolean gunrunning) {
        if (stack.isEmpty()) return false;
        if (GUNS != null && GUNS.gunClass.isInstance(stack.getItem())) {
            try {
                Identifier id = (Identifier) GUNS.gunId.invoke(stack.getItem(), stack);
                if (id == null) return false;
                Optional<?> entry = (Optional<?>) GUNS.index.invokeExact(id);
                if (entry.isEmpty()) return false;
                String type = (String) GUNS.category.invoke(entry.get());
                return "shotgun".equals(type) || gunrunning && ("smg".equals(type) || "pistol".equals(type));
            } catch (Throwable failure) {
                reportLookupError(failure);
                return false;
            }
        }
        return stack.is(SHOTGUNS) || gunrunning && (stack.is(SMGS) || stack.is(PISTOLS));
    }

    public static void updateMovement(ServerPlayer player, boolean maggie, boolean gunrunning) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        double compensation = 0;
        ItemStack stack = player.getMainHandItem();
        if (maggie && player.isAlive() && !player.isSpectator() && fastWeapon(stack, gunrunning)
                && GUNS != null && GUNS.gunClass.isInstance(stack.getItem())) {
            AttributeModifier weight = speed.getModifier(WEIGHT);
            AttributeModifier extra = speed.getModifier(EXTRA);
            double w = weight == null ? 0 : weight.amount();
            double normal = extra == null ? 0 : baseCarrySpeed(player);
            double current = extra == null ? 0 : extra.amount();
            // Cancel only the carry penalty. A stock that already reaches holstered speed
            // needs no bonus; aiming and reloading keep their own movement differences.
            if (Double.isFinite(w) && Double.isFinite(normal) && Double.isFinite(current)) {
                double total = (1 + w) * (1 + normal);
                if (total < 1 && normal > -1 && current > -1) {
                    double toHolstered = 1 / (1 + normal) - (1 + w);
                    double currentLimit = 1 / (1 + Math.max(current, 0)) - (1 + w);
                    compensation = Math.max(0, Math.min(toHolstered, currentLimit));
                }
            }
        }
        AttributeModifier previous = speed.getModifier(PASSIVE);
        if (compensation <= 0) {
            if (previous != null) speed.removeModifier(PASSIVE);
        } else if (previous == null || Math.abs(previous.amount() - compensation) > 0.000001) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(PASSIVE, compensation,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }

    private static double baseCarrySpeed(ServerPlayer player) {
        if (CARRY != null) {
            try {
                Object operator = CARRY.operator.invoke(player);
                Object cache = CARRY.cache.invoke(operator);
                if (cache != null) {
                    Object speed = CARRY.property.invoke(cache, "movement_speed");
                    if (speed != null) return (float) CARRY.base.invoke(speed);
                }
            } catch (Throwable failure) {
                reportLookupError(failure);
            }
        }
        return 0;
    }

    private static TagKey<Item> itemTag(String path) {
        return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("apexduet", path));
    }

    private record Guns(Class<?> gunClass, MethodHandle gunId, MethodHandle index, MethodHandle category) {}
    private record CarrySpeed(MethodHandle operator, MethodHandle cache, MethodHandle property, MethodHandle base) {}

    private static Guns loadGuns() {
        if (!FabricLoader.getInstance().isModLoaded("tacz")) return null;
        try {
            var lookup = MethodHandles.publicLookup();
            Class<?> gun = apiClass("api.item.IGun");
            Class<?> index = apiClass("resource.index.CommonGunIndex");
            // Avoid resolving TimelessAPI's unrelated client-only method signatures
            // on a dedicated server. Each handle binds only the named common method.
            return new Guns(gun,
                    lookup.findVirtual(gun, "getGunId", MethodType.methodType(Identifier.class, ItemStack.class)),
                    lookup.findStatic(apiClass("api.TimelessAPI"), "getCommonGunIndex",
                            MethodType.methodType(Optional.class, Identifier.class)),
                    lookup.findVirtual(index, "getType", MethodType.methodType(String.class)));
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("Unsupported TaCZ gun index API; item tags remain available", e);
            return null;
        }
    }

    private static CarrySpeed loadCarry() {
        try {
            var lookup = MethodHandles.publicLookup();
            Class<?> operator = apiClass("api.entity.IGunOperator");
            Class<?> cache = apiClass("resource.modifier.AttachmentCacheProperty");
            Class<?> speed = apiClass("resource.pojo.data.gun.MoveSpeed");
            return new CarrySpeed(
                    lookup.findStatic(operator, "fromLivingEntity", MethodType.methodType(operator, LivingEntity.class)),
                    lookup.findVirtual(operator, "getCacheProperty", MethodType.methodType(cache)),
                    lookup.findVirtual(cache, "getCache", MethodType.methodType(Object.class, String.class)),
                    lookup.findVirtual(speed, "getBaseMultiplier", MethodType.methodType(float.class)));
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("TaCZ attachment movement API unavailable; using the live weight modifier", e);
            return null;
        }
    }

    private static Class<?> apiClass(String path) throws ClassNotFoundException {
        return Class.forName("com.tacz.guns." + path, false, TaczBridge.class.getClassLoader());
    }

    private static void reportLookupError(Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) throw fatal;
        if (failure instanceof ThreadDeath fatal) throw fatal;
        if (!lookupErrorReported) {
            lookupErrorReported = true;
            LOGGER.warn("Could not read this TaCZ gun or attachment index", failure);
        }
    }
}
