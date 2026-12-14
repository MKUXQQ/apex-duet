package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Cell inspection only. The flash follows the can, then its charge follows the loose core. */
final class GreatswordCellFx {
    private GreatswordCellFx() {}

    private static final class Material {
        static final RenderType ARC = RenderTypes.energySwirl(
                Duet.id("textures/effect/greatsword_cell.png"), 0, 0);
    }

    // Centre and width of each isolated discharge in the 1920x1080 take, frames 4145..4164.
    private record Crop(int x, int y, int side) {}
    private static final Crop[] CROPS = {
        new Crop(1094,347,1152), new Crop(1100,352,1280), new Crop(1098,365,1280), new Crop(1090,441,1152),
        new Crop(1052,533,1056), new Crop(979,729,736), new Crop(955,720,720), new Crop(896,698,616),
        new Crop(876,700,546), new Crop(856,695,490), new Crop(851,702,424), new Crop(840,738,404),
        new Crop(829,788,392), new Crop(787,868,360), new Crop(763,923,350), new Crop(761,970,328),
        new Crop(750,1009,296), new Crop(746,1049,272), new Crop(744,1083,246), new Crop(736,1104,228)
    };

    static void submit(PoseStack poses, SubmitNodeCollector out, Motion.Pose cell, float t) {
        float frame = t * 30f - 137f;  // 133.60s, frame 4008, is the origin of this inspection.
        if (!(frame > -1 && frame < CROPS.length) || (cell == null && frame < 4)) return;
        out.order(4).submitCustomGeometry(poses, Material.ARC, (pose, vertices) -> {
            int first = (int) Math.floor(frame);
            float mix = frame - first;
            draw(pose, vertices, cell, first, 1 - mix);
            draw(pose, vertices, cell, first + 1, mix);
        });
    }

    private static void draw(PoseStack.Pose pose, VertexConsumer out, Motion.Pose cell, int index, float weight) {
        if (index < 0 || index >= CROPS.length || weight < 1f / 255f) return;
        Crop crop = CROPS[index];
        // Same 70 degree reference projection as the sword track. Keep sparks in prop
        // space so the caller's left hand mirror and third person pose both apply.
        float depth = .40f + Math.min(1f, index / 8f) * .18f;
        float scale = depth / 771.2f;
        float x = (crop.x - 960) * scale;
        float y = (540 - crop.y) * scale;
        if (index < 4 && cell != null) {
            float attach = (4 - index) * .25f;
            float ratio = depth / Math.max(.25f, -cell.z());
            x += (cell.x() * ratio + 120 * scale - x) * attach;
            y += (cell.y() * ratio + 11 * scale - y) * attach;
        }
        float half = crop.side * scale * .5f;
        float u = (index % 5 + .5f / 256) / 5;
        float v = (index / 5 + .5f / 256) / 4;
        float endU = u + 255f / 1280;
        float endV = v + 255f / 1024;
        // ENERGY_SWIRL adds RGB directly. Tint by the interpolation weight as well as alpha.
        vertex(pose, out, x - half, y - half, -depth, u, endV, weight);
        vertex(pose, out, x + half, y - half, -depth, endU, endV, weight);
        vertex(pose, out, x + half, y + half, -depth, endU, v, weight);
        vertex(pose, out, x - half, y + half, -depth, u, v, weight);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, float weight) {
        out.addVertex(pose, x, y, z).setColor(weight, weight, weight, weight).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(pose, 0, 0, 1);
    }
}
