package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class ButterflyKnifeItemModel implements NoDataSpecialModelRenderer {
    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return new ButterflyKnifeItemModel();
        }
    }

    public void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.25f, .493f, .5f);
        Mesh.OCTANE_KNIFE.submit(poses, collector, light, overlay);
        poses.popPose();
    }

    public void getExtents(Consumer<Vector3fc> output) {
        for (float x : new float[]{.0106f, .9907f})
            for (float y : new float[]{.4228f, .5766f})
                for (float z : new float[]{.4662f, .5337f}) output.accept(new Vector3f(x, y, z));
    }
}
