package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class GrandSlamItemModel implements NoDataSpecialModelRenderer {
    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());

        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx) {
            return new GrandSlamItemModel();
        }
    }

    public void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        Mesh.GRAND_SLAM.submit(poses, collector, light, overlay);
    }

    public void getExtents(Consumer<Vector3fc> output) {
        for (float x : new float[]{.44f, .56f})
            for (float y : new float[]{-.01f, .95f})
                for (float z : new float[]{.44f, .56f})
                    output.accept(new Vector3f(x, y, z));
    }
}
