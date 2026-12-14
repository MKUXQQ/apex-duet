package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import dev.apexduet.hero.SupplyItem.Kind;
import dev.apexduet.Duet;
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
import net.minecraft.resources.Identifier;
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
    private record Part(Mesh mesh, int group, Identifier texture, boolean translucent,int tint) {}
    private final Part[] parts;
    private final Vector3f minimum,maximum;
    private final Vector3f[] contacts = new Vector3f[6];
    private final float arcHeight,arcRadius;
    private final Track mechanismTrack, toolTrack;
    private final Kind kind;

    static synchronized SupplyItemModel model(Kind kind) {
        return MODELS.computeIfAbsent(kind, SupplyItemModel::new);
    }

    private SupplyItemModel(Kind kind) {
        this.kind = kind;
        String prefix = "supply_" + kind.path + "_";
        try (var in = resource(prefix + "native")) {
            if(in.readInt()!=0x5355504e || in.readInt()!=1)throw new IOException("Invalid native supply manifest");
            minimum=vector(in); maximum=vector(in);
            for(int i=0;i<contacts.length;i++)contacts[i]=vector(in);
            arcHeight=in.readFloat(); arcRadius=in.readFloat();
            int count=in.readInt();
            if(count<1 || count>24)throw new IOException("Invalid native supply part count");
            parts=new Part[count];
            for(int i=0;i<count;i++){
                int group=in.readUnsignedByte();
                boolean translucent=in.readBoolean();
                int tint=in.readInt();
                String name=in.readUTF(),atlas=in.readUTF();
                if(group>2)throw new IOException("Invalid native supply material");
                parts[i]=new Part(new Mesh(name,atlas),group,Duet.id("textures/item/"+atlas+".png"),translucent,tint);
            }
            if(in.read()!=-1)throw new IOException("Trailing native supply manifest data");
        } catch(IOException e){throw new UncheckedIOException(e);}
        try (var in = new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SupplyItemModel.class.getResourceAsStream("/assets/apexduet/geometry/" + prefix + "animation.bin"))))) {
            mechanismTrack = new Track(in);
            toolTrack = new Track(in);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static DataInputStream resource(String name){
        return new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SupplyItemModel.class.getResourceAsStream("/assets/apexduet/geometry/"+name+".bin"))));
    }
    private static Vector3f vector(DataInputStream in)throws IOException {
        return new Vector3f(in.readFloat(),in.readFloat(),in.readFloat());
    }
    Vector3f contact(int socket,Matrix4f body,Matrix4f part){
        var result=new Vector3f(contacts[socket]);
        if(part!=null)part.transformPosition(result);
        return body.transformPosition(result);
    }
    float arcHeight(){return arcHeight;}
    float arcRadius(){return arcRadius;}

    Matrix4f moving(boolean isTool, float time) { return (isTool ? toolTrack : mechanismTrack).at(time); }

    void draw(PoseStack p, SubmitNodeCollector c, int light, int overlay, Matrix4f mech, Matrix4f pen) {
        for(var part:parts){
            p.pushPose();
            if(part.group==1)p.mulPose(mech);
            else if(part.group==2)p.mulPose(pen);
            if(part.translucent)part.mesh.overlayStrip(p,c,light,overlay,part.texture,Float.MAX_VALUE,u->1);
            else part.mesh.submit(p,c,light,overlay,part.tint);
            p.popPose();
        }
    }

    @Override public void submit(PoseStack p, SubmitNodeCollector c, int light, int overlay, boolean foil, int outline) {
        p.pushPose();
        p.translate(.5f,.5f,.5f);
        draw(p,c,light,overlay,new Matrix4f(),new Matrix4f());
        p.popPose();
    }

    @Override public void getExtents(Consumer<Vector3fc> out) {
        for (int i=0;i<8;i++)out.accept(new Vector3f(.5f+((i&1)==0?minimum.x:maximum.x),
                .5f+((i&2)==0?minimum.y:maximum.y),.5f+((i&4)==0?minimum.z:maximum.z)));
    }
}
