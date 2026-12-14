package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;

/** The original CellSplit battery is visible only during its recorded inspect. */
public final class SerpentStingProps {
    public static void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                              int variant, float time, SerpentStingMotion.Sample sample) {
        if (variant == 2 && time >= 0 && time <= SerpentStingBatteryNative.duration())
            SerpentStingBatteryNative.submit(poses, collector, light, overlay, time);
    }

    private SerpentStingProps() {}
}
