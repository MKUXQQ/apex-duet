package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Final upgrade. Both display and the animated prop rotate around the open ring. */
public final class PrismKunaiItemModel implements NoDataSpecialModelRenderer {
    private static final Mesh BLADE = new Mesh("prism_kunai", "prism_kunai");

    static void draw(PoseStack poses, SubmitNodeCollector out, PrismMotion action,
                     float time, int light, PrismTrail.Path history) {
        PrismTrail.submit(poses, out, action, time, history);
        poses.pushPose();
        var at = history.at(time);
        poses.translate(at.x(), at.y(), at.z());
        poses.rotate(at.rotation());
        poses.rotateDegrees(com.mojang.math.Axis.ZP, -90);
        PrismSurface.submit(BLADE, poses, out, light, OverlayTexture.NO_OVERLAY);
        PrismGlow.submit(poses, out, action, time);
        poses.popPose();
    }

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        @Override public MapCodec<Definition> type() { return CODEC; }
        @Override public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return new PrismKunaiItemModel();
        }
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector out, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        PrismSurface.submit(BLADE, poses, out, light, overlay);
        poses.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (float x : new float[]{-.041f, .041f}) for (float y : new float[]{-.168f, .278f})
            for (float z : new float[]{-.015f, .015f}) out.accept(new Vector3f(.5f+x,.5f+y,.5f+z));
    }
}
