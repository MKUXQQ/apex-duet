package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import dev.apexduet.hero.SupplyItem.Kind;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class SupplyItemModel implements NoDataSpecialModelRenderer {
    public record Definition(Kind kind) implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC = Codec.STRING.comapFlatMap(name -> {
            for (Kind kind : Kind.values()) if (kind.path.equals(name)) return DataResult.success(kind);
            return DataResult.error(() -> "Unknown healing supply: " + name);
        }, (Kind kind) -> kind.path).fieldOf("kind").xmap(Definition::new, Definition::kind);
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext ctx) {
            return model(kind);
        }
    }

    private static final class Track {
        private final float px, py, pz;
        private final float[][] keys;

        Track(DataInputStream stream) throws IOException {
            px = stream.readFloat(); py = stream.readFloat(); pz = stream.readFloat();
            int count = stream.readInt();
            if (count <= 0 || count > 100) throw new IOException("Invalid supply track length: " + count);
            keys = new float[count][7];
            for (float[] k : keys) for (int i = 0; i < k.length; i++) k[i] = stream.readFloat();
        }

        Matrix4f at(float t) {
            int after = 0;
            while (after < keys.length - 1 && keys[after][0] < t) after++;
            float[] a = keys[Math.max(0, after - 1)], b = keys[after];
            float u = a == b ? 0 : Math.clamp((t - a[0]) / (b[0] - a[0]), 0f, 1f);
            u = u*u*(3f - 2f*u);
            float rad = (float) Math.PI / 180f;
            return new Matrix4f().translation(px+mix(a,b,1,u), py+mix(a,b,2,u), pz+mix(a,b,3,u))
                    .rotateZYX(rad*mix(a,b,6,u), rad*mix(a,b,5,u), rad*mix(a,b,4,u))
                    .translate(-px,-py,-pz);
        }

        private static float mix(float[] a, float[] b, int i, float u) { return a[i] + u*(b[i]-a[i]); }
    }

    private static final EnumMap<Kind,SupplyItemModel> MODELS = new EnumMap<>(Kind.class);
    private final Mesh body, mechanism, tool;
    private final Track mechanismTrack, toolTrack;
    private final Kind kind;

    static synchronized SupplyItemModel model(Kind kind) {
        return MODELS.computeIfAbsent(kind, SupplyItemModel::new);
    }

    private SupplyItemModel(Kind kind) {
        this.kind = kind;
        String prefix = "supply_" + kind.path + "_";
        body = new Mesh(prefix + "body", "supply_atlas");
        mechanism = new Mesh(prefix + "mechanism", "supply_atlas");
        tool = new Mesh(prefix + "tool", "supply_atlas");
        try (var in = new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SupplyItemModel.class.getResourceAsStream("/assets/apexduet/geometry/" + prefix + "animation.bin"))))) {
            mechanismTrack = new Track(in);
            toolTrack = new Track(in);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    Matrix4f moving(boolean isTool, float time) { return (isTool ? toolTrack : mechanismTrack).at(time); }

    void draw(PoseStack p, SubmitNodeCollector c, int light, int overlay, Matrix4f mech, Matrix4f pen) {
        body.submit(p,c,light,overlay);
        p.pushPose(); p.mulPose(mech); mechanism.submit(p,c,light,overlay); p.popPose();
        p.pushPose(); p.mulPose(pen); tool.submit(p,c,light,overlay); p.popPose();
    }

    @Override public void submit(PoseStack p, SubmitNodeCollector c, int light, int overlay, boolean foil, int outline) {
        p.pushPose();
        p.translate(.5f,.5f,.5f);
        body.submit(p,c,light,overlay);
        mechanism.submit(p,c,light,overlay);
        tool.submit(p,c,light,overlay);
        p.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        float x = switch (kind) { case SHIELD_CELL -> .2f; case SHIELD_BATTERY -> .25f; case SYRINGE -> .16f; case MED_KIT -> .33f; };
        float y = switch (kind) { case SHIELD_CELL -> .34f; case SHIELD_BATTERY -> .50f; case SYRINGE -> .38f; case MED_KIT -> .17f; };
        float z = kind == Kind.MED_KIT ? .27f : x;
        for (int i=0;i<8;i++) out.accept(new Vector3f(.5f + ((i&1)==0 ? -x:x),
                .5f + ((i&2)==0 ? -y:y), .5f + ((i&4)==0 ? -z:z)));
    }
}
