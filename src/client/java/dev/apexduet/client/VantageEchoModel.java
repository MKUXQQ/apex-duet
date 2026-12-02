package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class VantageEchoModel implements SpecialModelRenderer<CustomModelData> {
    public record Definition() implements SpecialModelRenderer.Unbaked<CustomModelData> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<CustomModelData> bake(BakingContext context) { return Rig.INSTANCE; }
    }

    private static final class Rig {
        static final VantageEchoModel INSTANCE = new VantageEchoModel();
    }

    private record Bone(int parent, float x, float y, float z, Mesh mesh) {}
    private record Sample(float[] a, float[] b, float t) {
        float channel(int index) { return a[index] + (b[index] - a[index]) * t; }
    }
    private record Clip(float ticks, float[][] frames) {
        Sample at(float time) {
            int intervals = frames.length - 1;
            float frame = (time % ticks) * intervals / ticks;
            int i = Math.min((int)frame, intervals - 1);
            return new Sample(frames[i], frames[i + 1], frame - i);
        }
    }
    private final Bone[] bones;
    private final int[][] children;
    private final Clip[] clips;

    private VantageEchoModel() {
        try (var in = new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                VantageEchoModel.class.getResourceAsStream("/assets/apexduet/geometry/echo_flight.bin"))))) {
            if (in.readInt() != 0x4543484f) throw new IOException("Invalid Echo flight rig");
            int count = in.readInt();
            if (count < 1 || count > 64) throw new IOException("Invalid Echo bone count: " + count);
            bones = new Bone[count];
            int[] sizes = new int[count];
            for (int i = 0; i < count; i++) {
                int parent = in.readInt();
                if (i == 0 ? parent != -1 : parent < 0 || parent >= i) throw new IOException("Invalid Echo parent");
                bones[i] = new Bone(parent, in.readFloat(), in.readFloat(), in.readFloat(),
                        new Mesh("echo_" + in.readUTF(), "vantage_echo"));
                if (i != 0) sizes[parent]++;
            }
            children = new int[count][];
            for (int i = 0; i < count; i++) children[i] = new int[sizes[i]];
            for (int i = count - 1; i > 0; i--) {
                int parent = bones[i].parent;
                children[parent][--sizes[parent]] = i;
            }
            if (in.readInt() != 3) throw new IOException("Expected Echo's Hover, Fly and Recall clips");
            clips = new Clip[3];
            for (int i = 0; i < clips.length; i++) {
                float ticks = in.readFloat();
                int intervals = in.readInt();
                if (!(ticks > 0) || intervals < 1 || intervals > 256) throw new IOException("Invalid Echo flight clip");
                float[][] frames = new float[intervals + 1][count * 6];
                for (float[] frame : frames) for (int j = 0; j < frame.length; j++) frame[j] = in.readFloat();
                clips[i] = new Clip(ticks, frames);
            }
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    @Override public CustomModelData extractArgument(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY);
    }

    private int clip(Float mode) {
        return mode != null && Float.isFinite(mode) ? Math.clamp(Math.round(mode), 0, clips.length - 1) : 0;
    }

    @Override public void submit(CustomModelData data, PoseStack poses, SubmitNodeCollector collector,
                                 int light, int overlay, boolean foil, int outline) {
        if (data == null) data = CustomModelData.EMPTY;
        var mc = Minecraft.getInstance();
        float time = mc.level == null ? 0 : Math.floorMod(mc.level.getGameTime(), 24000)
                + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        int current = clip(data.getFloat(0));
        Sample pose = clips[current].at(time);
        Sample previous = pose;
        float fraction = 1;
        Float old = data.getFloat(1), change = data.getFloat(2);
        if (old != null && change != null && Float.isFinite(change) && clip(old) != current) {
            float elapsed = time - change;
            if (elapsed < -12000) elapsed += 24000;
            if (elapsed > 12000) elapsed -= 24000;
            if (elapsed >= -1 && elapsed < 4) {
                previous = clips[clip(old)].at(time);
                float t = Math.clamp(elapsed / 4f, 0f, 1f);
                fraction = t*t*(3f - 2f*t);
            }
        }
        poses.pushPose();
        poses.translate(.5f, .5f, .5f);
        draw(0, pose, previous, fraction, poses, collector, light, overlay);
        poses.popPose();
    }

    private static float mix(Sample pose, Sample previous, float t, int channel) {
        float end = pose.channel(channel);
        if (t == 1) return end;
        float start = previous.channel(channel);
        return start + (end - start) * t;
    }

    private void draw(int index, Sample pose, Sample previous, float t, PoseStack p, SubmitNodeCollector c,
                      int light, int overlay) {
        Bone b = bones[index];
        int off = index * 6;
        float x = mix(pose, previous, t, off), y = mix(pose, previous, t, off + 1), z = mix(pose, previous, t, off + 2);
        float rx = mix(pose, previous, t, off + 3), ry = mix(pose, previous, t, off + 4), rz = mix(pose, previous, t, off + 5);
        p.pushPose();
        p.translate(b.x + x, b.y + y, b.z + z);
        if (rz != 0) p.rotateDegrees(Axis.ZP, rz);
        if (ry != 0) p.rotateDegrees(Axis.YP, ry);
        if (rx != 0) p.rotateDegrees(Axis.XP, rx);
        p.translate(-b.x, -b.y, -b.z);
        b.mesh.submit(p, c, light, overlay);
        for (int child : children[index]) draw(child, pose, previous, t, p, c, light, overlay);
        p.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (int i = 0; i < 8; i++) out.accept(new Vector3f(.5f + ((i & 1) == 0 ? -.75f : .75f),
                .5f + ((i & 2) == 0 ? -.74f : .74f), .5f + ((i & 4) == 0 ? -.50f : .32f)));
    }
}
