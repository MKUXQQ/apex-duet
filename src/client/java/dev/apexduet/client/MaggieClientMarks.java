package dev.apexduet.client;

import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public final class MaggieClientMarks {
    public static final int COLOR = 0xffff6a40;
    private static final int HIGHLIGHT_TICKS = 20;
    private static final WeakHashMap<Entity, Long> MARKS = new WeakHashMap<>();
    private static ClientLevel current;

    private MaggieClientMarks() {}

    public static void mark(int id) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) { clear(); return; }
        if (current != level) { clear(); current = level; }
        // Key the actual target, not an entity ID that might be reused after it leaves tracking range.
        Entity target = level.getEntity(id);
        if (!(target instanceof LivingEntity)) return;
        long now = level.getGameTime();
        MARKS.values().removeIf(expiry -> expiry <= now);
        MARKS.put(target, now + HIGHLIGHT_TICKS);
    }

    public static boolean visible(Entity target) {
        if (current == null || target.level() != current || current != Minecraft.getInstance().level) return false;
        var expiry = MARKS.get(target);
        if (expiry == null) return false;
        if (current.getGameTime() < expiry) return true;
        MARKS.remove(target);
        return false;
    }

    public static void clear() {
        MARKS.clear();
        current = null;
    }
}
