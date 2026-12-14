package dev.apexduet.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.apexduet.Duet;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Vector3f;
import static dev.apexduet.client.FoxBladeMotion.Clip;

/** Animated, source-shaped texture effects for the fox blades. */
final class FoxBladeTextureFx {
    private static final int TRAIL_SEGMENTS = 48;
    private static final float EQUIP_SUPPORT_DELAY = .25f;
    private static final float PLUME_START = .90f, PLUME_END = 3.17f;
    private static RenderType edge;
    private static RenderType face;
    private static RenderType sheen;
    private static RenderType ink;
    private static RenderType plume;
    private static RenderType swing;

    static void init() {
        if (edge != null) return;
        edge = create("fox_blade_edge", "fox_edge_flow", "FOX_EDGE", BlendFunction.LIGHTNING);
        face = create("fox_blade_face", "fox_face_flow", "FOX_FACE", BlendFunction.TRANSLUCENT);
        sheen = create("fox_blade_sheen", "fox_face_flow", "FOX_SHEEN", BlendFunction.TRANSLUCENT);
        ink = create("fox_blade_ink", "fox_ink_flow", "FOX_INK", BlendFunction.TRANSLUCENT);
        plume = create("fox_blade_plume", "fox_plume_flow", "FOX_PLUME", BlendFunction.TRANSLUCENT);
        swing = create("fox_blade_swing", "fox_swing_flow", "FOX_SWING", BlendFunction.TRANSLUCENT);
    }

    private static RenderType create(String name, String texture, String layer, BlendFunction blend) {
        var builder = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/" + name))
                .withVertexShader(Duet.id("core/fox_blade_texture"))
                .withFragmentShader(Duet.id("core/fox_blade_texture"))
                .withShaderDefine(layer)
                .withShaderDefine("FOX_INSPECT_END", FoxBladeMotion.duration(Clip.INSPECT))
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                // Minecraft 26.3 clears depth to zero and uses reverse-Z.
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(blend))
                .withCull(false);
        RenderPipeline pipeline = RenderPipelines.register(builder.build());
        RenderSetup setup = RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/" + texture + ".png"))
                .sortOnUpload().createRenderSetup();
        return dev.apexduet.client.mixin.RenderTypeInvoker.apexduet$create(name, setup);
    }

    static void aura(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right,
                     float time, boolean litDraw) {
        init();
        float inspectBlend = clip == Clip.INSPECT ? smoothstep(0, .12f, time)
                * (1 - smoothstep(FoxBladeMotion.duration(clip) - .18f, FoxBladeMotion.duration(clip), time)) : 0;
        // Equip has separate right/left sweeps. Inspect flames are nearly simultaneous, left just ahead.
        float phaseTime = Math.max(0, time + (clip == Clip.INSPECT && !right ? .025f * inspectBlend : 0)
                - (clip.equip() && !right ? EQUIP_SUPPORT_DELAY : 0));
        float handWeight = switch (clip) {
            case INSPECT, DRAW, REDRAW -> right ? 1f : .78f;
            case SLASH_RIGHT, COMBO_FINISH -> right ? 1f : .66f;
            case SLASH_LEFT -> right ? .66f : 1f;
            case HEAVY -> (time < .60f) != right ? 1f : .70f;
            default -> right ? 1f : .90f;
        };
        float strength = edgeStrength(clip, phaseTime, litDraw) * handWeight;
        if (clip == Clip.INSPECT)
            strength = .82f * (right ? 1f : .90f) * (1 - inspectBlend) + strength * inspectBlend;
        if (strength <= .01f) return;
        float inkStrength = switch (clip) {
            case INSPECT -> .46f - .15f * inspectBlend;
            case SLASH_RIGHT, SLASH_LEFT, HEAVY, COMBO_FINISH -> .56f * handWeight;
            case DRAW, REDRAW -> .46f * smoothstep(.02f, .18f, phaseTime);
            case SHEATHE -> .46f * (1f - smooth(time / FoxBladeMotion.duration(clip)));
            default -> .46f;
        };
        final float lightStrength = strength;
        submit(stack, out, sheen, 1, (pose, vertices) ->
                emitFace(materialSink(pose, vertices, clip, phaseTime), right, lightStrength));
        if (clip == Clip.INSPECT)
            submit(stack, out, face, 2, (pose, vertices) ->
                    emitFace(materialSink(pose, vertices, clip, phaseTime), right, lightStrength));
        submit(stack, out, ink, 3, (pose, vertices) ->
                emitInk(materialSink(pose, vertices, clip, phaseTime), right, time, inkStrength));
        if (clip == Clip.INSPECT && phaseTime >= PLUME_START && phaseTime <= PLUME_END)
            submit(stack, out, plume, 4, (pose, vertices) -> emitPlume(
                    materialSink(pose, vertices, clip, phaseTime), right,
                    (phaseTime - PLUME_START) * 1.6f / (PLUME_END - PLUME_START), right ? .98f : .84f));
        submit(stack, out, edge, 5, (pose, vertices) -> {
            FoxBladeVfx.Sink target = materialSink(pose, vertices, clip, phaseTime);
            emitBlade(target, right, time, lightStrength);
            if (clip.equip()) emitEquipSweep(target, right, phaseTime, lightStrength);
            float moteStrength = .16f + (inspectPulse(phaseTime) - .16f) * inspectBlend;
            emitMotes(target, right, time, lightStrength * moteStrength);
        });
    }

    static void trail(PoseStack stack, SubmitNodeCollector out, Clip clip, boolean right,
                      float time, FoxBladeVfx.Wrist history) {
        // Heavy is a single left-hand thrust; the later right-hand turn is a regrip.
        if ((clip == Clip.HEAVY || clip == Clip.SLASH_LEFT) && right) return;
        if ((clip == Clip.SLASH_RIGHT || clip == Clip.COMBO_FINISH) && !right) return;
        if (clip != Clip.SLASH_RIGHT && clip != Clip.SLASH_LEFT
                && clip != Clip.HEAVY && clip != Clip.COMBO_FINISH && clip != Clip.INSPECT && !clip.equip()) return;
        float start = switch (clip) {
            case DRAW, REDRAW -> right ? .10f : .35f;
            case SLASH_RIGHT, COMBO_FINISH -> 5f / 30;
            case SLASH_LEFT -> 6f / 30;
            case HEAVY -> 5f / 30;
            default -> time < 1 ? .17f : 97f / 30;
        };
        float end = switch (clip) {
            case DRAW, REDRAW -> right ? .37f : .58f;
            case SLASH_RIGHT -> 10f / 30;
            case SLASH_LEFT -> 11f / 30;
            case COMBO_FINISH -> 13f / 30;
            case HEAVY -> 11f / 30;
            default -> time < 1 ? .50f : 115f / 30;
        };
        if (time < start || time > end + .10f) return;
        init();
        float span = clip == Clip.INSPECT ? .15f : clip.equip() ? .13f : clip == Clip.HEAVY ? .18f : .16f;
        float strength = (clip == Clip.INSPECT ? .78f : clip.equip() ? .88f : clip == Clip.HEAVY ? .98f : .94f)
                * (1 - smoothstep(end, end + .10f, time));
        float newest = Math.min(time, end);
        float oldest = Math.max(start, time - span);
        if (newest - oldest < .003f) return;
        submit(stack, out, swing, 3, (pose, vertices) -> {
            if (clip == Clip.DRAW && !right)
                emitTurnTrail(sink(pose, vertices), history, oldest, newest, strength * .82f, false);
            else emitTrail(sink(pose, vertices), history, oldest, newest, strength, right);
        });
    }

    @FunctionalInterface
    private interface Geometry {
        void emit(PoseStack.Pose pose, VertexConsumer vertices);
    }

    private static void submit(PoseStack stack, SubmitNodeCollector out, RenderType type, int order, Geometry geometry) {
        // Different RenderTypes batch through a HashMap; equal orders cannot express layer order.
        out.order(order).submitCustomGeometry(stack, type, geometry::emit);
    }

    private static FoxBladeVfx.Sink sink(PoseStack.Pose pose, VertexConsumer out) {
        return (x, y, z, u, v, rgb, alpha) -> out.addVertex(pose, x, y, z).setUv(u, v)
                .setColor((rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255,
                        Math.round(255f * Math.clamp(alpha, 0f, 1f)));
    }

    private static FoxBladeVfx.Sink materialSink(PoseStack.Pose pose, VertexConsumer out,
                                                Clip clip, float time) {
        FoxBladeVfx.Sink target = sink(pose, out);
        if (clip != Clip.INSPECT && !clip.equip()) return target;
        // 0..4.234 = inspect, 6..7.167 = equip, 0xffff = continuous idle.
        int clock = Math.clamp(Math.round((time + (clip.equip() ? 6 : 0)) * 8192), 0, 65534);
        int encoded = ((clock >>> 8) << 16) | (clock & 255);
        return (x, y, z, u, v, rgb, alpha) ->
                target.vertex(x, y, z, u, v, (rgb & 0xff00) | encoded, alpha);
    }

    private static float edgeStrength(Clip clip, float time, boolean litDraw) {
        if (clip == Clip.SHEATHE)
            return .40f * (1f - smooth(time / FoxBladeMotion.duration(clip)));
        if (clip.equip()) return (litDraw ? .94f : .82f) * smoothstep(.02f, .14f, time);
        if (clip == Clip.INSPECT) return .90f + .10f * inspectPulse(time);
        if (clip == Clip.SLASH_RIGHT || clip == Clip.SLASH_LEFT
                || clip == Clip.HEAVY || clip == Clip.COMBO_FINISH) return .94f;
        return .82f;
    }

    private static float inspectPulse(float time) {
        float d = (time - 2.29f) / .16f;
        return (float) Math.exp(-d * d);
    }

    // The actual blade outline, sampled from fox_blades_right/left.bin.
    private static final float[] BLADE_X = { .205f, .25f, .32f, .415f, .5f, .566f,
            .615f, .652f, .675f, .695f, .713f, .728f, .745f };
    private static final float[] BLADE_LOW = { -.031f, -.030f, -.0295f, -.0278f, -.0237f,
            -.0181f, -.012f, -.0046f, .0023f, .0112f, .0222f, .0358f, .054f };
    private static final float[] BLADE_HIGH = { .027f, .027f, .0292f, .0311f, .0358f,
            .0396f, .0438f, .047f, .0488f, .0502f, .0515f, .0528f, .054f };

    // Follow the bevel, ridge and tapered point. Constant-depth plates separate in profile.
    private static final float[] RIDGE_Z = { .0096f,.0093f,.0089f,.0086f,.0081f,.0075f,
            .0068f,.0061f,.0055f,.0048f,.0041f,.0026f,0f };

    private static Vector3f facePoint(int i, int side, float u) {
        float height = BLADE_HIGH[i] - BLADE_LOW[i];
        float z = RIDGE_Z[i] * (u == 0 ? .18f : u == 1 ? .76f : 1.06f) + .00045f;
        return new Vector3f(BLADE_X[i], BLADE_LOW[i] + height * u, side * z);
    }

    private static void emitFace(FoxBladeVfx.Sink sink, boolean right, float alpha) {
        for (int side = -1; side <= 1; side += 2) for (int i = 0; i < BLADE_X.length - 1; i++) {
            float v0 = (BLADE_X[i] - .205f) / .54f, v1 = (BLADE_X[i + 1] - .205f) / .54f;
            for (int j = 0; j < 2; j++) {
                float u0 = j == 0 ? 0 : .48f, u1 = j == 0 ? .48f : 1;
                quad(sink, facePoint(i, side, u0), facePoint(i, side, u1),
                        facePoint(i + 1, side, u1), facePoint(i + 1, side, u0),
                        alpha, alpha, u0, u1, v0, v1, right);
            }
        }
    }

    private static void emitBlade(FoxBladeVfx.Sink sink, boolean right, float time, float alpha) {
        for (int side = -1; side <= 1; side += 2) for (int i = 0; i < BLADE_X.length - 1; i++) {
            float t0 = (BLADE_X[i] - .205f) / .54f, t1 = (BLADE_X[i + 1] - .205f) / .54f;
            float fade0 = alpha * smoothstep(0, .05f, t0);
            float fade1 = alpha * (1 - smoothstep(.98f, 1f, t1));
            quad(sink, new Vector3f(BLADE_X[i], BLADE_LOW[i] - .021f, 0),
                    new Vector3f(BLADE_X[i], BLADE_LOW[i] + .021f, side * RIDGE_Z[i] * .92f),
                    new Vector3f(BLADE_X[i + 1], BLADE_LOW[i + 1] + .021f, side * RIDGE_Z[i + 1] * .92f),
                    new Vector3f(BLADE_X[i + 1], BLADE_LOW[i + 1] - .021f, 0),
                    fade0, fade1, 0, 1, t0, t1, right);
        }
    }

    private static void emitInk(FoxBladeVfx.Sink sink, boolean right, float time, float alpha) {
        final int segments = 24, across = 3;
        // Two bent skins replace the intersecting cards that exposed a straight triangular ridge.
        for (int side = -1; side <= 1; side += 2) {
            float coverage = alpha * .96f;
            for (int i = 0; i < segments; i++) {
                float t0 = i / (float) segments, t1 = (i + 1f) / segments;
                float fade0 = coverage * smoothstep(0, .065f, t0) * (1 - smoothstep(.95f, 1f, t0));
                float fade1 = coverage * smoothstep(0, .065f, t1) * (1 - smoothstep(.95f, 1f, t1));
                for (int j = 0; j < across; j++) {
                    float u0 = j / (float) across, u1 = (j + 1f) / across;
                    quad(sink, inkPoint(t0, u0, side, time), inkPoint(t0, u1, side, time),
                            inkPoint(t1, u1, side, time), inkPoint(t1, u0, side, time),
                            fade0, fade1, u0, u1, t0, t1, right);
                }
            }
        }
    }

    private static Vector3f inkPoint(float along, float across, int side, float time) {
        float x = .205f + .54f * along;
        float rim = bladeRim(x);
        float radius = (across - .46f) * .20f * (1f - .28f * along);
        float bend = Math.abs(across - .5f) * 2;
        float wave = (float) Math.sin(time * 5.8f - along * 8.3f + side * .7f);
        return new Vector3f(x - .020f * bend * bend + .006f * wave * bend,
                rim + .002f + radius, side * (.006f + .019f * bend * bend)
                + .006f * wave * bend);
    }

    private static float bladeRim(float x) {
        int i = 0;
        while (i < BLADE_X.length - 2 && x > BLADE_X[i + 1]) i++;
        float t = (x - BLADE_X[i]) / (BLADE_X[i + 1] - BLADE_X[i]);
        return BLADE_LOW[i] + (BLADE_LOW[i + 1] - BLADE_LOW[i]) * t;
    }

    /** Curved sheets rooted on the real knife rim. Time is a single 0..1.6 s atlas age. */
    private static void emitPlume(FoxBladeVfx.Sink sink, boolean right, float time, float alpha) {
        if (time < 0 || time > 1.6f) return;
        float growth = smoothstep(0, .27f, time);
        float curl = smoothstep(.20f, .92f, time);
        // The one-shot atlas owns extinction; a second exit fade erases its coloured wake.
        float fade = smoothstep(0, .08f, time);
        for (int i = 0; i < 28; i++) {
            float v0 = i / 28f, v1 = (i + 1f) / 28f;
            int side = right ? 1 : -1;
            float a0 = alpha * fade * smoothstep(0, .06f, v0) * (1 - smoothstep(.93f, 1, v0));
            float a1 = alpha * fade * smoothstep(0, .06f, v1) * (1 - smoothstep(.93f, 1, v1));
            for (int j = 0; j < 6; j++) {
                float u0 = j / 6f, u1 = (j + 1f) / 6f;
                quad(sink, plumePoint(v0, u0, side, growth, curl, time), plumePoint(v0, u1, side, growth, curl, time),
                        plumePoint(v1, u1, side, growth, curl, time), plumePoint(v1, u0, side, growth, curl, time),
                        a0, a1, u0, u1, v0, v1, right);
            }
        }
    }

    private static Vector3f plumePoint(float along, float across, int side, float growth, float curl, float time) {
        float x = .205f + .54f * along;
        float rim = bladeRim(x);
        float outward = across * growth;
        float bend = outward * outward;
        float flutter = .006f * (float) Math.sin(time * 7.3f - along * 8.0f)
                + .003f * (float) Math.sin(time * 11.7f + along * 13.0f);
        float fold = (float) Math.sin(Math.PI * outward);
        return new Vector3f(x - .124f * outward * curl + flutter * bend,
                rim + .005f - .164f * outward * (1 - .22f * along) + flutter * bend,
                side * (.003f + .032f * fold * curl) + flutter * bend * .6f);
    }

    private static void emitMotes(FoxBladeVfx.Sink sink, boolean right, float time, float alpha) {
        for (int i = 0; i < 7; i++) {
            float age = (time * .71f + i * .391f) % 1f;
            float x = .23f + .46f * ((i * .618f) % 1) - age * .055f;
            float y = bladeRim(x) - age * (.074f + .019f * (i % 3));
            float radius = .0022f + .0007f * (i % 3);
            float fade = alpha * (float) Math.sin(Math.PI * age);
            float z = (right ? 1 : -1) * (.003f + age * .024f);
            Vector3f a = new Vector3f(x - radius, y, z);
            Vector3f b = new Vector3f(x, y + radius * 1.8f, z);
            Vector3f c = new Vector3f(x + radius, y, z);
            Vector3f d = new Vector3f(x, y - radius * 1.8f, z);
            quad(sink, a, b, c, d, fade, fade, .35f, .65f, .35f, .65f, right);
        }
    }

    private static void emitEquipSweep(FoxBladeVfx.Sink sink, boolean right, float time, float alpha) {
        if (time < .025f || time > .32f) return;
        float front = smoothstep(.025f, .27f, time);
        float fade = alpha * (1 - smoothstep(.22f, .32f, time));
        for (int side = -1; side <= 1; side += 2) for (int i = 0; i < BLADE_X.length - 1; i++) {
            float a = (BLADE_X[i] - .205f) / .54f, b = (BLADE_X[i + 1] - .205f) / .54f;
            float w0 = fade * (float) Math.exp(-Math.pow((a - front) / .11f, 2));
            float w1 = fade * (float) Math.exp(-Math.pow((b - front) / .11f, 2));
            quad(sink, facePoint(i, side, 0), facePoint(i, side, .48f),
                    facePoint(i + 1, side, .48f), facePoint(i + 1, side, 0),
                    w0, w1, .44f, .56f, a, b, right);
        }
    }

    /** First-equip left tip stays off-screen: sweep the visible blade belly through the same recorded roll. */
    private static void emitTurnTrail(FoxBladeVfx.Sink sink, FoxBladeVfx.Wrist history,
                                      float old, float now, float alpha, boolean right) {
        Vector3f inner = null, outer = null;
        for (int i = 0; i <= TRAIL_SEGMENTS; i++) {
            float t = i / (float) TRAIL_SEGMENTS;
            float time = old + (now - old) * t;
            // The rootward belly is visible; put U=.735 there instead of beside the off-screen tip.
            Vector3f tip = trailPoint(history, time, .08f, .016f);
            Vector3f belly = trailPoint(history, time, .38f, .016f);
            float opening = smoothstep(0, .12f, t) * (1 - smoothstep(.82f, 1f, t));
            Vector3f nextInner = new Vector3f(tip).lerp(belly, opening);
            if (i > 0) {
                float t0 = (i - 1f) / TRAIL_SEGMENTS;
                ribbonQuad(sink, inner, outer, tip, nextInner,
                        alpha * smoothstep(0, .22f, t0), alpha * smoothstep(0, .22f, t),
                        0, 1, t0, t, right);
            }
            inner = nextInner;
            outer = tip;
        }
    }

    private static void emitTrail(FoxBladeVfx.Sink sink, FoxBladeVfx.Wrist history,
                                  float old, float now, float alpha, boolean right) {
        Vector3f[] tips = new Vector3f[TRAIL_SEGMENTS + 1];
        float[] distances = new float[TRAIL_SEGMENTS + 1];
        float travel = 0;
        for (int i = 0; i <= TRAIL_SEGMENTS; i++) {
            tips[i] = trailPoint(history, old + (now - old) * i / TRAIL_SEGMENTS, 1f, .016f);
            if (i > 0) {
                Vector3f a = tips[i - 1], b = tips[i];
                float da = Math.max(.05f, -a.z), db = Math.max(.05f, -b.z);
                travel += (float) Math.hypot(b.x / db - a.x / da, b.y / db - a.y / da);
            }
            distances[i] = travel;
        }
        if (travel < .004f) return;
        float[] widthCaps = new float[TRAIL_SEGMENTS + 1];
        java.util.Arrays.fill(widthCaps, Float.POSITIVE_INFINITY);
        for (int i = 1; i < TRAIL_SEGMENTS; i++) {
            Vector3f a = tips[Math.max(0, i - 2)], b = tips[i],
                    c = tips[Math.min(TRAIL_SEGMENTS, i + 2)];
            float da = Math.max(.05f, -a.z), db = Math.max(.05f, -b.z), dc = Math.max(.05f, -c.z);
            float abX = b.x / db - a.x / da, abY = b.y / db - a.y / da;
            float bcX = c.x / dc - b.x / db, bcY = c.y / dc - b.y / db;
            float cross = Math.abs(abX * bcY - abY * bcX);
            if (cross > 1e-8f) {
                float radius = (float) (Math.hypot(abX, abY) * Math.hypot(bcX, bcY)
                        * Math.hypot(abX + bcX, abY + bcY) / (2 * cross));
                widthCaps[i] = .70f * radius / .735f;
            }
        }
        // Ease into a tight reversal over distance, keeping the geometric curvature cap intact.
        for (int i = 1; i <= TRAIL_SEGMENTS; i++)
            widthCaps[i] = Math.min(widthCaps[i], widthCaps[i - 1] + .77f * (distances[i] - distances[i - 1]));
        for (int i = TRAIL_SEGMENTS - 1; i >= 0; i--)
            widthCaps[i] = Math.min(widthCaps[i], widthCaps[i + 1] + .77f * (distances[i + 1] - distances[i]));
        Vector3f inner = null, outer = null, previousNormal = null;
        for (int i = 0; i <= TRAIL_SEGMENTS; i++) {
            float t = distances[i] / travel;
            Vector3f tip = tips[i], a = tips[Math.max(0, i - 2)],
                    b = tips[Math.min(TRAIL_SEGMENTS, i + 2)];
            float da = Math.max(.05f, -a.z), db = Math.max(.05f, -b.z);
            Vector3f normal = new Vector3f(-(b.y / db - a.y / da), b.x / db - a.x / da, 0);
            if (normal.lengthSquared() < 1e-8f)
                normal.set(previousNormal == null ? new Vector3f(0, right ? 1 : -1, 0) : previousNormal);
            else normal.normalize();
            if (previousNormal != null && normal.dot(previousNormal) < 0) normal.negate();
            previousNormal = normal;
            // Arc-length UVs keep a slowing wrist from squeezing the texture into a triangular wedge.
            float localTravel = distances[Math.min(TRAIL_SEGMENTS, i + 2)]
                    - distances[Math.max(0, i - 2)];
            float speed = smoothstep(0, travel / TRAIL_SEGMENTS * 2, localTravel);
            float width = Math.max(.05f, -tip.z) * Math.min(.49f, travel * .60f) * speed
                    * (float) Math.pow(Math.max(0, Math.sin(Math.PI * t)), .65)
                    * smoothstep(0, .12f, t) * (1 - smoothstep(.82f, 1f, t));
            // A wide inner edge can fold over itself in a tight turn and expose radial seams.
            float cap = Math.min(widthCaps[i], Math.min(widthCaps[Math.max(0, i - 1)],
                    widthCaps[Math.min(TRAIL_SEGMENTS, i + 1)]));
            width = Math.min(width, Math.max(.05f, -tip.z) * cap);
            Vector3f nextInner = new Vector3f(tip).fma(-.735f * width, normal);
            Vector3f nextOuter = new Vector3f(tip).fma(.265f * width, normal);
            if (i > 0) {
                float t0 = distances[i - 1] / travel;
                ribbonQuad(sink, inner, outer, nextOuter, nextInner,
                        alpha * smoothstep(0, .22f, t0), alpha * smoothstep(0, .22f, t),
                        0, 1, t0, t, right);
            }
            inner = nextInner;
            outer = nextOuter;
        }
    }

    private static void ribbonQuad(FoxBladeVfx.Sink sink, Vector3f a, Vector3f b,
                                   Vector3f c, Vector3f d, float alpha0, float alpha1,
                                   float u0, float u1, float v0, float v1, boolean right) {
        // Subdivide across the bent band as well as along its path.
        for (int j = 0; j < 4; j++) {
            float q0 = j / 4f, q1 = (j + 1f) / 4;
            quad(sink, new Vector3f(a).lerp(b, q0), new Vector3f(a).lerp(b, q1),
                    new Vector3f(d).lerp(c, q1), new Vector3f(d).lerp(c, q0),
                    alpha0, alpha1, u0 + (u1 - u0) * q0, u0 + (u1 - u0) * q1, v0, v1, right);
        }
    }

    private static Vector3f trailPoint(FoxBladeVfx.Wrist history, float time, float along, float z) {
        return FoxBladeVfx.position(history.at(time), .16f + .59f * along,
                FoxBladeVfx.edgeY(along), z);
    }

    private static void quad(FoxBladeVfx.Sink sink, Vector3f a, Vector3f b,
                             Vector3f c, Vector3f d, float alpha0, float alpha1,
                             float u0, float u1, float v0, float v1, boolean right) {
        quad(sink, a, b, c, d, alpha0, alpha1, u0, u1, v0, v1, right, 0);
    }

    private static void quad(FoxBladeVfx.Sink sink, Vector3f a, Vector3f b,
                             Vector3f c, Vector3f d, float alpha0, float alpha1,
                             float u0, float u1, float v0, float v1, boolean right, float offset) {
        int green = Math.round(255 * (1f - ((right ? 0 : .47f) + offset) / 6.4f));
        int phase = 0xff00ff | (green << 8);
        sink.vertex(a.x, a.y, a.z, u0, v0, phase, alpha0);
        sink.vertex(b.x, b.y, b.z, u1, v0, phase, alpha0);
        sink.vertex(c.x, c.y, c.z, u1, v1, phase, alpha1);
        sink.vertex(d.x, d.y, d.z, u0, v1, phase, alpha1);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = Math.clamp((value - edge0) / (edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float smooth(float value) { return smoothstep(0, 1, value); }

    private FoxBladeTextureFx() {}
}
