package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class RaikiriItemModel implements NoDataSpecialModelRenderer {
    private static final Mesh BLADE = new Mesh("raikiri","raikiri");
    private static final Mesh SHEATH = new Mesh("raikiri_sheath","raikiri");

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        @Override public MapCodec<Definition> type() { return CODEC; }
        @Override public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx) { return new RaikiriItemModel(); }
    }
    private static void place(PoseStack poses, Motion.Pose at) {
        poses.pushPose();
        poses.translate(at.x(),at.y(),at.z());
        poses.rotate(at.rotation());
    }
    static void draw(PoseStack poses, SubmitNodeCollector out, int light, RaikiriMotion action, float time,
                     RaikiriMotion.Sample sample, boolean free, RaikiriFx.Path history) {
        if (sample.hasSheath(free)) {
            place(poses,sample.sheath());
            RaikiriSurface.submit(SHEATH,poses,out,light);
            poses.popPose();
        }
        place(poses,sample.blade());
        RaikiriSurface.submit(BLADE,poses,out,light);
        RaikiriFx.edge(poses,out,action,time,sample,free);
        poses.popPose();
        RaikiriFx.trail(poses,out,action,time,history);
    }
    @Override public void submit(PoseStack poses,SubmitNodeCollector out,int light,int overlay,boolean foil,int outline) {
        poses.pushPose();
        poses.translate(.185f,.46f,.5f);
        RaikiriSurface.submit(BLADE,poses,out,light);
        poses.popPose();
    }
    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (float x : new float[]{-.13f,1.13f}) for (float y : new float[]{.38f,.56f})
            for (float z : new float[]{.46f,.54f}) out.accept(new Vector3f(x,y,z));
    }
}
