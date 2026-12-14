package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class ShadowHookItemModel implements NoDataSpecialModelRenderer {
    private static final Mesh HOOK = new Mesh("shadow_hook", "shadow_hook");

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        @Override public MapCodec<Definition> type() { return CODEC; }
        @Override public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx) {
            return new ShadowHookItemModel();
        }
    }

    static void draw(PoseStack poses, SubmitNodeCollector out, int light, ShadowHookMotion action, float time,
                     ShadowHookMotion.Sample current, ShadowHookFx.Path history) {
        var ring = current.blade();
        poses.pushPose();
        poses.translate(ring.x(), ring.y(), ring.z());
        poses.rotate(ring.rotation());
        ShadowHookSurface.submit(HOOK, poses, out, light);
        ShadowHookFx.edge(poses, out, action, time);
        poses.popPose();
        ShadowHookFx.trail(poses, out, action, time, history);
    }

    @Override public void submit(PoseStack poses, SubmitNodeCollector out, int light, int overlay, boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.378f, .4525f, .5f);
        ShadowHookSurface.submit(HOOK, poses, out, light);
        poses.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (float x : new float[]{.33f, .67f}) for (float y : new float[]{.398f, .602f})
            for (float z : new float[]{.478f, .522f}) out.accept(new Vector3f(x, y, z));
    }
}
