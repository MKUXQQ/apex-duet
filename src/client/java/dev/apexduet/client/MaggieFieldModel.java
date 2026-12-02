package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import dev.apexduet.hero.MaggieVisual;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class MaggieFieldModel implements SpecialModelRenderer<List<Float>> {
    private static final Identifier FIRE = Duet.id("textures/item/maggie_field.png");
    private static final Mesh PUCK = new Mesh("surge_puck", "surge_puck");
    private static final Mesh[] PLATES = {new Mesh("ball_plate_a", "wrecking_ball"), new Mesh("ball_plate_b", "wrecking_ball")};
    private static final float TAU = (float)(Math.PI * 2);

    public record Definition() implements SpecialModelRenderer.Unbaked<List<Float>> {
        public static final MapCodec<Definition> CODEC = MapCodec.unit(new Definition());
        public MapCodec<Definition> type() { return CODEC; }
        public SpecialModelRenderer<List<Float>> bake(BakingContext context) { return new MaggieFieldModel(); }
    }

    @Override public List<Float> extractArgument(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY).floats();
    }

    @Override public void submit(List<Float> data, PoseStack p, SubmitNodeCollector collector,
                                 int light, int overlay, boolean foil, int outline) {
        var mc = Minecraft.getInstance();
        if (data == null || data.size() < 4 || mc.level == null) return;
        int kind = data.get(0).intValue();
        float now = (float)(mc.level.getGameTime() % 24000) + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float age = age(now, data.get(1)), a = data.get(2), b = data.get(3);
        p.pushPose();
        p.translate(.5f, .5f, .5f);
        if (kind == MaggieVisual.SHARD) {
            float size = Math.clamp(b, .4f, 1.1f) * (1f - .93f * smooth((age - 23) / 8f));
            p.scale(size, size, size);
            PLATES[a < .5f ? 0 : 1].submit(p, collector, light, overlay);
            p.popPose();
            return;
        }
        if (kind == MaggieVisual.PUCK) PUCK.submit(p, collector, light, overlay);
        collector.submitCustomGeometry(p, RenderTypes.entityTranslucentEmissive(FIRE), (pose, consumer) -> {
            var s = new Surface(pose, consumer);
            switch (kind) {
                case MaggieVisual.PUCK -> puck(s, age, a < 0 ? -1 : age(now, a));
                case MaggieVisual.JET -> jet(s, age, Math.clamp(a, 0f, MaggieVisual.BIG_JET_LENGTH),
                        Math.clamp(b, .2f, MaggieVisual.BIG_JET_RADIUS));
                case MaggieVisual.MAGMA -> magma(s, age, a, b);
                case MaggieVisual.BLAST -> burst(s, age, a, b, true);
                case MaggieVisual.IMPACT -> burst(s, age, a, b, false);
            }
        });
        p.popPose();
    }

    private static float age(float now, float start) {
        float d = now - start;
        if (d < -12000) d += 24000;
        if (d > 12000) d -= 24000;
        return Math.max(0, d);
    }

    private static float sin(float a) { return (float)Math.sin(a); }
    private static float cos(float a) { return (float)Math.cos(a); }
    private static float unit(float x) { return Math.clamp(x, 0f, 1f); }
    private static float smooth(float x) { x = unit(x); return x*x*(3-2*x); }
    private static int color(int rgb, float opacity) { return Math.round(255f*unit(opacity)) << 24 | rgb; }

    // 64x32 tiles: eight hand-shaped flame frames, one soft luminous spot, one neutral white swatch.
    private record Surface(PoseStack.Pose pose, VertexConsumer v) {
        void vertex(float x, float y, float z, float u, float w, int color) {
            var m = pose.pose();
            v.addVertex(m.m00()*x + m.m10()*y + m.m20()*z + m.m30(),
                    m.m01()*x + m.m11()*y + m.m21()*z + m.m31(),
                    m.m02()*x + m.m12()*y + m.m22()*z + m.m32(), color, u, w,
                    OverlayTexture.NO_OVERLAY, 0xf000f0, 0, 1, 0);
        }
        void image(int tile, float tx, float ty, float x, float y, float z, int color) {
            vertex(x,y,z, ((tile % 4) * 64 + .5f + 63f*tx)/256f,
                    ((tile / 4) * 32 + .5f + 31f*ty)/96f, color);
        }
        void flat(float x, float y, float z, int color) { vertex(x, y, z, .375f, .8333333f, color); }
    }

    private static void jet(Surface s, float age, float length, float radius) {
        if (length < .02f) return;
        float ignite = smooth((age + 1)/3f), t = age*.23f;
        int frame = (int)(age*.83f) & 7;
        // Curved sheets pass through the centreline, so the cone has substance from every azimuth.
        for (int side = 0; side < 4; side++) {
            float base = (float)Math.PI*side/4f;
            int tint = color(side == 3 ? 0xffe5a2 : 0xffffff,
                    (side == 3 ? .84f : .96f) * (.55f + .45f * ignite));
            for (int i = 0; i < 9; i++) {
                float u = i/9f, v = (i+1)/9f;
                jetVertex(s, side, base, t, u, -1, length, radius, frame, tint);
                jetVertex(s, side, base, t, v, -1, length, radius, frame, tint);
                jetVertex(s, side, base, t, v, 1, length, radius, frame, tint);
                jetVertex(s, side, base, t, u, 1, length, radius, frame, tint);
            }
        }
        // A determined number of advecting tongues marks the actual burn radius at the edge of the jet.
        for (int i = 0; i < 10; i++) {
            float u = (age * .035f + i * .618034f) % 1f;
            float v = Math.min(.999f, u + .18f);
            if (u > .985f) continue;
            float ang = i * 2.39996f + .25f * sin(t * .6f + i);
            float x = cos(ang), y = sin(ang);
            float r0 = .79f * MaggieVisual.jetRadius(u * length, length, radius);
            float r1 = .98f * MaggieVisual.jetRadius(v * length, length, radius);
            float w = r0 * (.13f + .05f * sin(t + i));
            int alpha = color(0xffd497, sin(u*(float)Math.PI)*.81f);
            int tile = (frame + i) & 7;
            s.image(tile, .20f, 0, x*r0-y*w, y*r0+x*w, u*length, alpha);
            s.image(tile, .88f, 0, x*r1-y*w*.35f, y*r1+x*w*.35f, v*length, alpha);
            s.image(tile, .88f, 1, x*r1+y*w*.35f, y*r1-x*w*.35f, v*length, alpha);
            s.image(tile, .20f, 1, x*r0+y*w, y*r0-x*w, u*length, alpha);
        }
        float r = (.22f + .025f*sin(t*2)) * radius;
        glow(s, 0, 0, .015f, r*1.8f, 0, 0, 0, r*1.8f, 0, color(0xff761e, .75f));
        glow(s, 0, 0, .022f, r*.8f, 0, 0, 0, r*.8f, 0, color(0xfff1bb, .98f));
        int bolts = 8;
        for (int n = 0; n < bolts; n++) {
            float u = (age*.061f+n*.618034f)%1f;
            float angle = n*2.39996f + .21f*sin(t+n);
            float rr = MaggieVisual.jetRadius(u * length, length, radius) * (.71f+.25f*u);
            float x = rr*cos(angle), y = rr*sin(angle);
            float z = length*u, z1 = Math.min(length, z+.045f+.16f*(1-u));
            float w = .012f+.012f*(1-u);
            int tail = color(0xff5c11,0), head = color(0xffc66b,sin(u*(float)Math.PI)*.81f);
            s.flat(x-w,y,z,tail); s.flat(x+w,y,z,tail);
            s.flat(x+w*.35f,y,z1,head); s.flat(x-w*.35f,y,z1,head);
        }
    }

    private static void jetVertex(Surface s, int sheet, float base, float time, float u, int sign,
                                  float len, float radius, int frame, int tint) {
        float a = base + .22f*sin(u*8f - time*.6f + sheet) + u*.48f;
        float envelope = MaggieVisual.jetRadius(u * len, len, radius);
        float ripple = .98f + .035f*sin(u*13f-time*2 + sheet*.81f);
        float x = .032f*envelope*u*sin(time-u*6.1f+sheet*.25f);
        float y = .04f*envelope*u*sin(time*.78f-u*7f);
        float r = sign*envelope*ripple*(sheet == 3 ? .62f : 1f);
        s.image((frame+2*sheet)&7, u, sign < 0 ? 0 : 1,
                x+r*cos(a), y+r*sin(a), len*u, tint);
    }

    private static void puck(Surface s, float age, float fired) {
        float wave = .5f+.5f*sin(age*.14f);
        glow(s,0,.118f,0,.54f,0,0,0,0,.54f,color(0x129bff,.24f+.11f*wave));
        float sweep = age*.042f;
        for (int i=0; i<4; i++) {
            float start = sweep + (float)Math.PI*.5f*i;
            ring(s,0,.123f,0,.366f,.390f,start,1.01f,7,0,
                    color(0x20ddff,.30f),color(0xb4ffff,.78f));
        }
        if (fired < 0 || fired >= 15) return;
        float q = fired/15f, fade = 1-smooth(q);
        ring(s,0,.12f+.23f*q,0,.44f+.55f*q,.50f+.55f*q,0,TAU,28,0,
                color(0x168af0,.16f*fade),color(0x72f6ff,.86f*fade));
        glow(s,0,.13f,0,.68f,0,0,0,0,.68f,color(0x73eeff,.73f*fade));
    }

    private static void magma(Surface s, float age, float radius, float lifetime) {
        if (age >= lifetime) return;
        float fade = smooth((lifetime-age)/13f)*(.70f+.30f*smooth((age+1)/6f));
        glow(s,0,.012f,0,radius,0,0,0,0,radius,color(0xff4110,.84f*fade));
        for (int n=0; n<5; n++) {
            float dir = n*2.399963f, x = n == 0 ? 0 : .43f*radius*cos(dir);
            float z = n == 0 ? 0 : .43f*radius*sin(dir);
            float t = age*.21f + n*.87f;
            float tall = (.61f+.20f*sin(t) + (n==0?.27f:0))*fade;
            float w = radius*(n==0?.32f:.24f);
            for (int layer=0; layer<2; layer++) {
                float a = dir + layer*(float)Math.PI*.5f;
                float ax=w*cos(a), az=w*sin(a), dx=.085f*sin(t+n), dz=.06f*cos(t*.8f+n);
                int fr = ((int)(age*.81f)+n+layer*2)&7, c = color(0xffe7ae,.88f*fade);
                s.image(fr,0,0,x-ax,.025f,z-az,c); s.image(fr,1,0,x+dx-ax,tall,z+dz-az,c);
                s.image(fr,1,1,x+dx+ax,tall,z+dz+az,c); s.image(fr,0,1,x+ax,.025f,z+az,c);
            }
        }
    }

    private static void burst(Surface s, float age, float radius, float lifetime, boolean shock) {
        float t = unit(age/Math.max(1,lifetime));
        if (t >= 1) return;
        float fade = 1-smooth(t);
        if (shock) {
            float r = radius*(.19f+.81f*(1-(1-t)*(1-t)));
            for (int plane=0; plane<3; plane++) {
                float width = (.075f+.085f*(1-t))*(plane==0?1:.62f);
                int outside=color(0x60e2ff,fade*(plane==0?.89f:.53f));
                ring(s,0,0,0,r-width,r,0,TAU,32,plane,color(0x098cd5,fade*.03f),outside);
                ring(s,0,0,0,r,r+width*.35f,0,TAU,32,plane,outside,color(0xa0ffff,fade*.06f));
            }
            float flash = 1-smooth(t/.43f), r0 = radius*(.31f+.2f*t);
            glow(s,0,0,0,r0,0,0,0,r0,0,color(0xffcf74,flash));
            glow(s,0,0,0,0,0,r0,0,r0,0,color(0xffffc9,flash));
        } else {
            float r=radius*(.27f+.87f*t);
            ring(s,0,0,.025f,r-.033f,r,0,TAU,20,1,color(0xff5a12,.08f*fade),color(0xffbc60,.83f*fade));
            glow(s,0,0,.031f,r,0,0,0,r,0,color(0xff9729,fade*.9f));
        }
        int count = shock?18:11;
        for (int n=0; n<count; n++) {
            float a=n*2.399963f;
            float y=shock ? 1-2*(n+.5f)/count : sin(a);
            float z=shock ? sin(a)*(float)Math.sqrt(1-y*y) : .24f+.34f*((n*7)%11)/11f;
            float x=shock ? cos(a)*(float)Math.sqrt(1-y*y) : cos(a);
            float r=radius*(.19f+.8f*t), len=radius*(.08f+.10f*fade), w=(shock?.034f:.014f)*fade;
            int tail=color(0xfa5b16,0f), head=color(n%3==0&&shock?0x91f3ff:0xffd589,fade);
            float wx=cos(a+1.5708f)*w, wz=sin(a+1.5708f)*w;
            s.flat(x*r-wx,y*r,z*r-wz,tail); s.flat(x*r+wx,y*r,z*r+wz,tail);
            s.flat(x*(r+len)+wx*.35f,y*(r+len),z*(r+len)+wz*.35f,head);
            s.flat(x*(r+len)-wx*.35f,y*(r+len),z*(r+len)-wz*.35f,head);
        }
    }

    private static void glow(Surface s, float x, float y, float z, float ax, float ay, float az,
                             float bx, float by, float bz, int color) {
        s.image(8,0,0,x-ax-bx,y-ay-by,z-az-bz,color);
        s.image(8,1,0,x+ax-bx,y+ay-by,z+az-bz,color);
        s.image(8,1,1,x+ax+bx,y+ay+by,z+az+bz,color);
        s.image(8,0,1,x-ax+bx,y-ay+by,z-az+bz,color);
    }

    private static void ring(Surface s, float x, float y, float z, float inner, float outer,
                             float start, float span, int segments, int plane, int in, int out) {
        for (int i=0; i<segments; i++) {
            float a=start+span*i/segments, b=start+span*(i+1)/segments;
            float ca=cos(a), sa=sin(a), cb=cos(b), sb=sin(b);
            ringPoint(s,x,y,z,inner,ca,sa,plane,in); ringPoint(s,x,y,z,inner,cb,sb,plane,in);
            ringPoint(s,x,y,z,outer,cb,sb,plane,out); ringPoint(s,x,y,z,outer,ca,sa,plane,out);
        }
    }
    private static void ringPoint(Surface s, float x, float y, float z, float r, float c, float h, int plane, int color) {
        if (plane==0) s.flat(x+r*c,y,z+r*h,color);
        else if (plane==1) s.flat(x+r*c,y+r*h,z,color);
        else s.flat(x,y+r*c,z+r*h,color);
    }

    @Override public void getExtents(Consumer<Vector3fc> output) {
        output.accept(new Vector3f(-3.5f,-3.5f,-3.5f));
        output.accept(new Vector3f(4.5f,4.5f,MaggieVisual.BIG_JET_LENGTH + .5f));
    }
}
