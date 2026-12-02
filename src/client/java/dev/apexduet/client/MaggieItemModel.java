package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class MaggieItemModel implements SpecialModelRenderer<Float> {
    private final boolean ball;

    private MaggieItemModel(boolean ball) { this.ball = ball; }

    public record Definition(boolean ball) implements SpecialModelRenderer.Unbaked<Float> {
        public static final MapCodec<Definition> CODEC =
                Codec.BOOL.fieldOf("ball").xmap(Definition::new, Definition::ball);
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Float> bake(BakingContext ctx) { return new MaggieItemModel(ball); }
    }

    private static final class Drill {
        static final Mesh BODY = new Mesh("drill_body", "riot_drill");
        static final Mesh BIT = new Mesh("drill_bit", "riot_drill");
        static final Mesh[] ARMS = new Mesh[4];
        // Exact hinge origins from the four arm groups; source +X maps to local +Z.
        static final float[] X = {4.352809f, -2.377951f, -4.352809f, 2.377951f};
        static final float[] Y = {2.377951f, 4.352809f, -2.377951f, -4.352809f};
        static {
            for (int i = 0; i < 4; i++) ARMS[i] = new Mesh("drill_arm" + (i + 1), "riot_drill");
        }
    }

    private static final class Ball {
        static final Mesh SHELL = new Mesh("ball_shell", "wrecking_ball");
        static final Mesh LIGHTS = new Mesh("ball_lights", "wrecking_ball");
    }

    public Float extractArgument(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY);
        return data.getFloat(0);
    }

    public void submit(Float event, PoseStack poses, SubmitNodeCollector collector, int light, int overlay,
                       boolean foil, int outline) {
        var mc = Minecraft.getInstance();
        float phase = -1f;
        if (event != null && mc.level != null && Float.isFinite(event)) {
            float now = (mc.level.getGameTime() % 24000L) + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float ticks = ball ? event - now : now - event;
            if (ticks < -12000f) ticks += 24000f;
            if (ticks > 12000f) ticks -= 24000f;
            phase = Math.max(0f, ticks);
        }
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        if (ball) drawBall(poses, collector, light, overlay, phase);
        else drawDrill(poses, collector, light, overlay, phase);
        poses.popPose();
    }

    static void drawBall(PoseStack p, SubmitNodeCollector c, int light, int overlay, float remaining) {
        Ball.SHELL.submit(p, c, light, overlay);
        boolean dim = remaining >= 0 && remaining <= 18 && ((int) remaining / 3) % 2 == 1;
        Ball.LIGHTS.submit(p, c, dim ? light : 0xf000f0, overlay, dim ? 0xff617482 : -1);
    }

    static void drawDrill(PoseStack p, SubmitNodeCollector c, int light, int overlay, float age) {
        Drill.BODY.submit(p, c, light, overlay);
        p.pushPose();
        if (age >= 0) p.rotateDegrees(Axis.ZP, (age * 37f) % 360f);
        Drill.BIT.submit(p, c, light, overlay);
        p.popPose();
        float t = Math.clamp(age / 6f, 0f, 1f);
        float angle = (float) Math.toRadians(24f * t * t * (3f - 2f*t));
        for (int i = 0; i < 4; i++) {
            p.pushPose();
            if (t > 0) {
                float x = Drill.X[i] / 32f, y = Drill.Y[i] / 32f, z = -9.2f / 32f;
                float r = (float) Math.hypot(x, y);
                p.translate(x, y, z);
                p.rotate(new Quaternionf().rotationAxis(angle, -y/r, x/r, 0));
                p.translate(-x, -y, -z);
            }
            Drill.ARMS[i].submit(p, c, light, overlay);
            p.popPose();
        }
    }

    public void getExtents(Consumer<Vector3fc> output) {
        float r = ball ? .52f : .51f;
        for (int i = 0; i < 8; i++) output.accept(new Vector3f(
                .5f + ((i & 1) == 0 ? -r : r), .5f + ((i & 2) == 0 ? -r : r),
                .5f + ((i & 4) == 0 ? (ball ? -r : -.423f) : (ball ? r : .606f))));
    }
}
