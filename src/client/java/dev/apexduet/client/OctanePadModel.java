package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** The display carries the server tick at which the folded pad landed. */
public final class OctanePadModel implements SpecialModelRenderer<Float> {
    private static final Mesh PAD = new Mesh("octane_launch_pad", "octane_launch_pad");

    public record Definition() implements SpecialModelRenderer.Unbaked<Float> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Float> bake(BakingContext context) { return new OctanePadModel(); }
    }

    @Override
    public Float extractArgument(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY).getFloat(0);
    }

    @Override
    public void submit(Float deployed, PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                       boolean foil, int outline) {
        // ItemStackRenderState centers fixed/gui models around .5; the mesh itself uses a world-origin base.
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        var client = Minecraft.getInstance();
        float elapsed = Float.POSITIVE_INFINITY;
        if (deployed != null && Float.isFinite(deployed) && client.level != null) {
            // Server clocks wrap at 24,000 ticks. Each pad expires after 6,000.
            int age = Math.floorMod(client.level.getGameTime() - deployed.longValue() + 12000L, 24000) - 12000;
            elapsed = deployed < 0 ? 0f : Math.max(0f, age + client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        }
        if (!OctanePadDeployment.submit(elapsed, poses, collector, light, overlay)) {
            PAD.submit(poses, collector, light, overlay);
        }
        poses.popPose();
    }

    @Override
    public void getExtents(Consumer<Vector3fc> output) {
        for (float x : new float[]{-.3681f, 1.3661f})
            for (float y : new float[]{.4976f, .7876f})
                for (float z : new float[]{-.3080f, 1.3083f})
                    output.accept(new Vector3f(x, y, z));
    }
}
