package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.EnumSet;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Vector3f;

/** Keep the vanilla arm's UV islands intact across the bend, including the optional outer layer. */
final class ShadowHookSleeve {
    private static final int[] ROWS = {-2, 0, 2, 4, 6, 7, 8, 10};
    private static final int LAST = ROWS.length - 1;
    private static final Layer[] LAYERS = new Layer[8];
    static {
        for (int i = 0; i < LAYERS.length; i++) {
            boolean right = (i & 1) != 0, slim = (i & 2) != 0, outer = (i & 4) != 0;
            LAYERS[i] = new Layer(right ? 40 : outer ? 48 : 32, right ? outer ? 32 : 16 : 48,
                    slim ? 3 : 4, outer ? .25f : 0);
        }
    }

    private static final class Scratch {
        final Vector3f[] points = new Vector3f[ROWS.length * 4];
        final Vector3f normal = new Vector3f(), diagonal = new Vector3f();
        Scratch() {
            for (int i = 0; i < points.length; i++) points[i] = new Vector3f();
        }
    }
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    static void draw(PlayerRenderState state, PoseStack stack, SubmitNodeCollector out, int light,
                     ArmFrame main, boolean skinRight) {
        var avatar = state.avatarRenderState;
        int index = (skinRight ? 1 : 0) + (avatar.skin.model() == PlayerModelType.SLIM ? 2 : 0);
        boolean sleeve = skinRight ? avatar.showRightSleeve : avatar.showLeftSleeve;
        var bend = ShadowHookArms.bend(main);
        out.submitCustomGeometry(stack, RenderTypes.entityTranslucent(avatar.skin.body().texturePath()), (pose, v) -> {
            var scratch = SCRATCH.get();
            LAYERS[index].emit(bend, pose, v, light, scratch);
            if (sleeve) LAYERS[index + 4].emit(bend, pose, v, light, scratch);
        });
    }

    private record Corner(int point, float u, float v) {}

    private static final class Layer {
        final Corner[] corners = new Corner[(LAST * 4 + 2) * 4];
        final float[] y = new float[ROWS.length];
        final float x, z;

        Layer(int u, int v, int width, float pad) {
            x = width * .5f + pad;
            z = 2 + pad;
            for (int i = 0; i <= LAST; i++) y[i] = ROWS[i];
            y[0] -= pad;
            y[LAST] += pad;
            var cube = new ModelPart.Cube(u, v, -width * .5f, -2, -2, width, 12, 4,
                    pad, pad, pad, false, 64, 64, EnumSet.allOf(Direction.class));
            int n = 0;
            for (var face : cube.polygons) {
                var vertices = face.vertices();
                boolean cap = face.normal().y() != 0;
                for (int j = 0; j < (cap ? 1 : LAST); j++) {
                    for (int k = 0; k < 4; k++) {
                        var a = vertices[k];
                        int row = a.y() < 0 ? j : cap ? LAST : j + 1;
                        int point = row * 4 + (a.x() > 0 ? 2 : 0) + (a.z() > 0 ? 1 : 0);
                        float texV = a.v();
                        if (!cap) {
                            var b = vertices[3 - k];
                            texV += (b.v() - a.v()) * ((y[row] - a.y()) / (b.y() - a.y()));
                        }
                        corners[n++] = new Corner(point, a.u(), texV);
                    }
                }
            }
        }

        void emit(ShadowHookArms.Bend bend, PoseStack.Pose pose, VertexConsumer out, int light, Scratch scratch) {
            var p = scratch.points;
            for (int i = 0; i < p.length; i++) {
                bend.point((i & 2) == 0 ? -x : x, y[i / 4], (i & 1) == 0 ? -z : z, p[i]);
            }
            int flip = pose.pose().determinant3x3() < 0 ? 3 : 0;
            for (int i = 0; i < corners.length; i += 4) {
                // Both diagonals contribute to lighting when the cross sections turn between rows.
                var n = p[corners[i + 2].point].sub(p[corners[i].point], scratch.normal);
                n.cross(p[corners[i + 3].point].sub(p[corners[i + 1].point], scratch.diagonal)).normalize();
                pose.transformNormal(n.x, n.y, n.z, n);
                for (int k = 0; k < 4; k++) {
                    var c = corners[i + (k ^ flip)];
                    out.addVertex(pose, p[c.point]).setColor(-1).setUv(c.u, c.v)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(n.x, n.y, n.z);
                }
            }
        }
    }

    private ShadowHookSleeve() {}
}
