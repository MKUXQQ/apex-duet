package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** One grip-local mesh for both hands, dropped items and the inventory. */
public final class GreatswordItemModel implements NoDataSpecialModelRenderer {
    private static final Mesh SWORD = new Mesh("greatsword", "greatsword");

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx) {
            return new GreatswordItemModel();
        }
    }

    static void draw(PoseStack poses, SubmitNodeCollector collector, int light, Motion.Pose grip,
                     GreatswordMotion.Clip clip, float time) {
        poses.pushPose();
        poses.translate(grip.x(), grip.y(), grip.z());
        poses.rotate(grip.rotation());
        GreatswordSurface.submit(SWORD, poses, collector, light, OverlayTexture.NO_OVERLAY);
        GreatswordArc.submit(poses, collector, clip, time);
        poses.popPose();
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector out, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(0, .5f, .5f);
        GreatswordSurface.submit(SWORD, poses, out, light, overlay);
        poses.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (float x : new float[]{-.22011f, 1.22f})
            for (float y : new float[]{.33f, .67f})
                for (float z : new float[]{.46112f, .53888f}) out.accept(new Vector3f(x, y, z));
    }
}
