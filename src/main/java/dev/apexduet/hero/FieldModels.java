package dev.apexduet.hero;

import com.mojang.math.Transformation;
import dev.apexduet.hero.mixin.FieldDisplayAccess;
import dev.apexduet.hero.mixin.FieldItemAccess;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class FieldModels {
    private FieldModels() {}

    // Clients receive vanilla displays. Transient casts must never leave an orphan in a chunk save.
    static Display.ItemDisplay item(ServerLevel level, Item item, Vec3 point, Quaternionf rotation, long clock) {
        return spawn(level, item, point, rotation, clock < 0 ? List.of() : List.of(clock(clock)),
                item == HeroItems.BALL ? WreckingBall.MODEL_SCALE : 1f);
    }

    private static Display.ItemDisplay spawn(ServerLevel level, Item item, Vec3 point, Quaternionf rotation,
                                             List<Float> data, float size) {
        var display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level) {
            @Override public boolean shouldBeSaved() { return false; }
        };
        configure(display, item, data);
        ((FieldItemAccess)display).apexduet$context(ItemDisplayContext.FIXED);
        var access = (FieldDisplayAccess)display;
        access.apexduet$movementLerp(1);
        access.apexduet$lerp(1);
        pose(display, point, rotation, size);
        return level.addFreshEntity(display) ? display : null;
    }

    private static float clock(long tick) { return (float)Math.floorMod(tick, 24000); }

    static void foldedPad(Display.ItemDisplay display) { configure(display,HeroItems.OCTANE_PAD,List.of(-1f)); }

    static void itemClock(Display.ItemDisplay display, Item item, long clock) {
        configure(display, item, List.of(clock(clock)));
    }

    private static void configure(Display.ItemDisplay display, Item item, List<Float> values) {
        var stack = new ItemStack(item);
        if (!values.isEmpty()) stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(values, List.of(), List.of(), List.of()));
        ((FieldItemAccess)display).apexduet$stack(stack);
    }

    static void pose(Display.ItemDisplay display, Vec3 point, Quaternionf rotation) {
        pose(display, point, rotation, 1);
    }

    static void pose(Display.ItemDisplay display, Vec3 point, Quaternionf rotation, float scale) {
        if (!display.position().equals(point)) {
            display.setPos(point);
            display.needsSync = true;
        }
        var access = (FieldDisplayAccess)display;
        access.apexduet$transform(new Transformation(null, rotation, scale == 1 ? null : new Vector3f(scale), null));
        access.apexduet$start(0);
    }

    static Quaternionf facing(Vec3 direction) {
        return new Quaternionf().rotationTo(0, 0, 1, (float)direction.x, (float)direction.y, (float)direction.z);
    }

    static Display.ItemDisplay effect(ServerLevel level, Vec3 pos, Quaternionf rotation, int kind,
                                      long start, float a, float b) {
        return spawn(level, HeroItems.FIELD, pos, rotation, List.of((float) kind, clock(start), a, b), 1);
    }

    static void effectArgs(Display.ItemDisplay display, int kind, long start, float a, float b) {
        configure(display, HeroItems.FIELD, List.of((float) kind, clock(start), a, b));
    }

    static Display.ItemDisplay pad(ServerLevel level, Vec3 surface, Vec3 forward) {
        var rotation = new Quaternionf().rotationY((float)Math.atan2(forward.x, forward.z));
        return effect(level, surface.add(0, .011, 0), rotation, MaggieVisual.PUCK, level.getGameTime(), -1, 0);
    }
}
