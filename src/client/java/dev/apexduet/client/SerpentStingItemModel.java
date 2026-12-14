package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Official Hooksword mesh, submitted from its original grip origin. */
public final class SerpentStingItemModel implements NoDataSpecialModelRenderer {
    public static final float FIRST_PERSON_SCALE = .47f;
    private static final float WORLD_SCALE = .56f;
    private static final float HELD_GRIP_OFFSET_X = .160f;
    private static final Mesh BLADE = new Mesh("serpent_sting_blade", "serpent_sting");
    private static final Mesh HANDLE = new Mesh("serpent_sting_handle", "serpent_sting");
    private static final Mesh GUARD = new Mesh("serpent_sting_guard", "serpent_sting");

    public static void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay, int kills) {
        for (Mesh mesh : new Mesh[]{BLADE, HANDLE, GUARD}) {
            mesh.submitSurface(poses, collector, SerpentStingMaterial.base(), 1);
            mesh.submitSurface(poses, collector.order(1), SerpentStingMaterial.glow(), 1);
        }
    }

    /** Submit the held model from the fixed grip origin at the center of its handle. */
    public static void submitHeld(PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                                  Motion.Pose knife, float energy, float killCount, float clock) {
        submitHeld(poses, collector, light, overlay, knife, energy, killCount, clock, null);
    }

    public static void submitHeld(PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                                  Motion.Pose knife, float energy, float killCount, float clock,
                                  org.joml.Matrix4f[] joints) {
        poses.pushPose();
        poses.translate(knife.x(), knife.y(), knife.z());
        poses.rotate(knife.rotation());
        poses.scale(FIRST_PERSON_SCALE, FIRST_PERSON_SCALE, FIRST_PERSON_SCALE);
        poses.translate(HELD_GRIP_OFFSET_X, 0f, 0f);
        if (joints == null) submit(poses, collector, light, overlay, 0);
        else SerpentStingSkin.submit(poses, collector, light, overlay, joints);
        poses.popPose();
    }

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return new SerpentStingItemModel();
        }
    }

    @Override
    public void submit(PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                       boolean foil, int outline) {
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        poses.scale(WORLD_SCALE, WORLD_SCALE, WORLD_SCALE);
        submit(poses, collector, light, overlay, 0);
        poses.popPose();
    }

    @Override
    public void getExtents(Consumer<Vector3fc> output) {
        for (float x : new float[]{.5f - .444131f * WORLD_SCALE, .5f + 1.162608f * WORLD_SCALE})
            for (float y : new float[]{.5f - .198096f * WORLD_SCALE, .5f + .171338f * WORLD_SCALE})
                for (float z : new float[]{.5f - .023340f * WORLD_SCALE, .5f + .023292f * WORLD_SCALE})
                    output.accept(new Vector3f(x, y, z));
    }
}
