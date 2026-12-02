package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class VantageRifleModel implements NoDataSpecialModelRenderer {
    private static final Mesh RIFLE = new Mesh("vantage_rifle", "vantage_rifle");
    // Baked adjacent ranges for "Offset side bar" and "Side latch wheel" in the original model.
    private static final int ACTION_START=1668, ACTION_END=1908, END=7984;

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(BakingContext context) { return new VantageRifleModel(); }
    }

    // Hand-space grip at the origin, the optic and barrel point down -Z.
    public static void draw(PoseStack poses, SubmitNodeCollector collector, int light, int overlay) {
        RIFLE.submit(poses, collector, light, overlay);
    }

    static void draw(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, float slide) {
        if (slide < .001f) {
            draw(poses,collector,light,overlay);
            return;
        }
        RIFLE.submitRange(poses,collector,light,overlay,-1,0,ACTION_START);
        RIFLE.submitRange(poses,collector,light,overlay,-1,ACTION_END,END);
        poses.pushPose();
        poses.translate(0,.009f*slide,.073f*slide);
        RIFLE.submitRange(poses,collector,light,overlay,-1,ACTION_START,ACTION_END);
        poses.popPose();
    }

    public void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.5f, .395f, .79f);
        draw(poses, collector, light, overlay);
        poses.popPose();
    }

    public void getExtents(Consumer<Vector3fc> output) {
        for (float x : new float[]{.43f,.57f})
            for (float y : new float[]{.29f,.71f})
                for (float z : new float[]{-.28f,1.28f})
                    output.accept(new Vector3f(x,y,z));
    }
}
