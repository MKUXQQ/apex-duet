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
import dev.apexduet.hero.FoxCombatEffects;
import dev.apexduet.hero.FoxCombatEffects.Packet;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.phys.Vec3;

/** Small world-space confirmations; finishers only arrive from an explicit server event. */
public final class FoxCombatFxClient {
    private static final int MAX_BURSTS = 24;
    private static final double RANGE_SQUARED = 48 * 48;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create(() -> "apexduet:fox_combat_fx");
    private static ClientLevel world;
    private static RenderType film, light;

    private record Burst(Packet packet, long born) {}
    private record Visual(Packet packet, double age, float safety) {}
    private record Frame(Vec3 camera, Vec3 right, Vec3 up, List<Visual> bursts) {}

    public static void init() {
        if (film != null) return;
        film = material("fox_combat_film", "fox_swing_flow", "FOX_SWING", BlendFunction.TRANSLUCENT);
        light = material("fox_combat_light", "fox_edge_flow", "FOX_EDGE", BlendFunction.LIGHTNING);
        ClientPlayNetworking.registerGlobalReceiver(Packet.TYPE, (packet, context) -> {
            ClientLevel level = context.client().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())
                    || !finite(packet.position()) || !finite(packet.normal())
                    || packet.kind() < FoxCombatEffects.BLOCK || packet.kind() > FoxCombatEffects.FINISHER) return;
            changeLevel(level);
            if (context.client().player == null
                    || context.client().player.getEyePosition().distanceToSqr(packet.position()) > RANGE_SQUARED) return;
            // A fatal contact is represented by its kill crest rather than two coincident flashes.
            if (packet.kind() >= FoxCombatEffects.KILL)
                BURSTS.removeIf(b -> b.packet().attackerId() == packet.attackerId()
                        && b.packet().victimId() == packet.victimId()
                        && Math.abs(b.packet().tick() - packet.tick()) <= 2);
            if (packet.kind() == FoxCombatEffects.FINISHER) {
                long count = BURSTS.stream().filter(b -> b.packet().kind() == FoxCombatEffects.FINISHER).count();
                if (count >= 2) {
                    for (int i = 0; i < BURSTS.size(); i++) if (BURSTS.get(i).packet().kind() == FoxCombatEffects.FINISHER) {
                        BURSTS.remove(i); break;
                    }
                }
            }
            if (BURSTS.size() >= MAX_BURSTS) BURSTS.removeFirst();
            BURSTS.add(new Burst(packet, level.getGameTime()));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> changeLevel(null));
        LevelExtractionEvents.END_EXTRACTION.register(FoxCombatFxClient::extract);
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            Frame frame = ((FabricRenderState)(Object)context.levelState()).getData(FRAME);
            if (frame == null) return;
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), film, (pose, vertices) -> {
                Surface surface = new Surface(pose, vertices, frame);
                for (Visual burst : frame.bursts()) draw(surface, burst, false);
            });
            context.submitNodeCollector().order(1).submitCustomGeometry(context.poseStack(), light, (pose, vertices) -> {
                Surface surface = new Surface(pose, vertices, frame);
                for (Visual burst : frame.bursts()) draw(surface, burst, true);
            });
        });
    }

    private static RenderType material(String name, String texture, String define, BlendFunction blend) {
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/" + name))
                .withVertexShader(Duet.id("core/fox_blade_texture"))
                .withFragmentShader(Duet.id("core/fox_blade_texture"))
                .withShaderDefine(define).withShaderDefine("FOX_COMBAT")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(blend)).withCull(false).build());
        return dev.apexduet.client.mixin.RenderTypeInvoker.apexduet$create(name, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/" + texture + ".png"))
                .sortOnUpload().createRenderSetup());
    }

    private static void changeLevel(ClientLevel next) {
        if (world == next) return;
        world = next; BURSTS.clear();
    }

    private static double duration(int kind) {
        return switch (kind) {
            case FoxCombatEffects.BLOCK -> .18;
            case FoxCombatEffects.ENTITY -> .14;
            case FoxCombatEffects.KILL -> .40;
            default -> 2.40;
        };
    }

    private static void extract(LevelExtractionContext context) {
        ClientLevel level = context.level();
        changeLevel(level);
        double now = level.getGameTime() + context.deltaTracker().getGameTimeDeltaPartialTick(false);
        BURSTS.removeIf(b -> (now - b.born()) * .05 > duration(b.packet().kind()));
        var state = (FabricRenderState)(Object)context.levelState();
        if (BURSTS.isEmpty()) { state.setData(FRAME, null); return; }
        var camera = context.camera();
        Vec3 eye = camera.position(), right = new Vec3(camera.leftVector()).reverse();
        Vec3 up = new Vec3(camera.upVector()), forward = new Vec3(camera.forwardVector());
        var visible = new ArrayList<Visual>(BURSTS.size());
        for (Burst burst : BURSTS) {
            Vec3 ray = burst.packet().position().subtract(eye);
            double depth = ray.dot(forward);
            if (ray.lengthSqr() > RANGE_SQUARED || depth < .08) continue;
            double radial = Math.hypot(ray.dot(right), ray.dot(up)) / depth;
            float safety = (float)(.65 + .35 * smooth(.035, .075, radial));
            visible.add(new Visual(burst.packet(), Math.max(0, (now - burst.born()) * .05), safety));
        }
        state.setData(FRAME, visible.isEmpty() ? null : new Frame(eye, right, up, List.copyOf(visible)));
    }

    private record Surface(PoseStack.Pose pose, VertexConsumer vertices, Frame frame) {
        void vertex(Vec3 point, float alpha, double u, double v, double phase) {
            Vec3 local = point.subtract(frame.camera());
            int green = Math.clamp((int)Math.round(255 * (1 - phase / 6.4)), 0, 255);
            vertices.addVertex(pose, (float)local.x, (float)local.y, (float)local.z)
                    .setUv((float)u, (float)v).setColor(255, green, 255, Math.clamp(Math.round(alpha * 255), 0, 255));
        }

        void strip(Vec3 a, Vec3 b, Vec3 side, double wa, double wb, float aa, float ab,
                   double v0, double v1, double phase, boolean glow) {
            double inner = glow ? .5 : .735;
            double outer = 1 - inner;
            vertex(a.add(side.scale(-wa * inner)), aa, 0, v0, phase);
            vertex(a.add(side.scale(wa * outer)), aa, 1, v0, phase);
            vertex(b.add(side.scale(wb * outer)), ab, 1, v1, phase);
            vertex(b.add(side.scale(-wb * inner)), ab, 0, v1, phase);
        }

        void curve(Vec3 a, Vec3 control, Vec3 b, Vec3 planeNormal, double width, float alpha,
                   double phase, boolean glow, int steps) {
            Vec3 previous = a;
            double previousWidth = 0;
            float previousAlpha = 0;
            for (int i = 1; i <= steps; i++) {
                double t = i / (double)steps, q = 1 - t;
                Vec3 point = a.scale(q * q).add(control.scale(2 * t * q)).add(b.scale(t * t));
                Vec3 tangent = point.subtract(previous), side = planeNormal.cross(tangent);
                if (side.lengthSqr() < 1e-12) side = frame.up();
                else side = side.normalize();
                double taper = Math.pow(Math.sin(Math.PI * t), .7);
                double nextWidth = width * taper;
                float nextAlpha = alpha * (float)smooth(0, .12, t);
                strip(previous, point, side, previousWidth, nextWidth, previousAlpha, nextAlpha,
                        (i - 1.) / steps, t, phase, glow);
                previous = point; previousWidth = nextWidth; previousAlpha = nextAlpha;
            }
        }

        void diamond(Vec3 center, Vec3 direction, double length, double width, float alpha, double phase) {
            Vec3 axis = direction.lengthSqr() < 1e-12 ? frame.up() : direction.normalize();
            Vec3 side = axis.cross(frame.camera().subtract(center));
            if (side.lengthSqr() < 1e-12) side = frame.right();
            else side = side.normalize();
            vertex(center.add(axis.scale(-length * .5)), alpha * .45f, .5, .15, phase);
            vertex(center.add(side.scale(width)), alpha, 0, .5, phase);
            vertex(center.add(axis.scale(length * .5)), alpha, .5, .85, phase);
            vertex(center.add(side.scale(-width)), alpha, 1, .5, phase);
        }
    }

    private static void draw(Surface surface, Visual visual, boolean glow) {
        switch (visual.packet().kind()) {
            case FoxCombatEffects.BLOCK, FoxCombatEffects.ENTITY -> impact(surface, visual, glow);
            case FoxCombatEffects.KILL -> kill(surface, visual, glow);
            case FoxCombatEffects.FINISHER -> finisher(surface, visual, glow);
            default -> { }
        }
    }

    private static void impact(Surface s, Visual v, boolean glow) {
        Packet p = v.packet();
        boolean wall = p.kind() == FoxCombatEffects.BLOCK;
        double age = v.age(), life = duration(p.kind());
        double expansion = 1 - Math.pow(1 - Math.min(1, age / life), 3);
        float fade = (float)(1 - smooth(.025, life, age));
        Vec3 n = unit(p.normal(), s.frame().camera().subtract(p.position()));
        Vec3 side = unit(UP.cross(n), s.frame().right()), rise = n.cross(side).normalize();
        Vec3 center = p.position().add(n.scale(.018));
        float alpha = fade * (glow ? .76f * v.safety() : .66f);
        double span = (wall ? .22 : .18) * (.72 + .28 * expansion);
        double width = (glow ? .012 : .040) * (.45 + .55 * fade);
        Vec3 diagonal = side.scale(.88).add(rise.scale(.48));
        s.curve(center.add(diagonal.scale(-span)), center.add(rise.scale(.025)),
                center.add(diagonal.scale(span)), n, width, alpha, .13, glow, 12);
        if (!wall) s.curve(center.add(side.scale(-span * .45)).add(rise.scale(span * .7)), center,
                center.add(side.scale(span * .45)).add(rise.scale(-span * .7)), n,
                width * .62, alpha * .62f, .36, glow, 10);
        if (!glow) return;
        int count = wall ? 6 : 4;
        for (int i = 0; i < count; i++) {
            double angle = i * 2.399963 + (p.attackerId() & 7) * .31;
            Vec3 velocity = n.scale(.30 + i * .055).add(side.scale(Math.cos(angle) * (.45 + .07 * i)))
                    .add(rise.scale(Math.sin(angle) * .58 + .25));
            Vec3 point = center.add(velocity.scale(age)).add(0, -.8 * age * age, 0);
            double length = (.026 + .009 * (i % 4)) * (.35 + .65 * fade);
            s.diamond(point, velocity.add(0, -1.6 * age, 0), length, .003 + (i % 2) * .001,
                    fade * .72f * v.safety(), i * .19);
        }
    }

    private static void kill(Surface s, Visual v, boolean glow) {
        double t = v.age();
        float alpha = (float)(smooth(0, .035, t) * (1 - smooth(.13, .40, t)));
        Vec3 center = v.packet().position().add(0, .16 * smooth(0, .40, t), 0);
        foxFace(s, center, .32, alpha * (glow ? v.safety() * .72f : .72f), glow, .27);
        if (glow) {
            for (int i = 0; i < 5; i++) {
                Vec3 velocity = s.frame().right().scale((i - 2) * .12).add(s.frame().up().scale(.3 + .055 * i));
                s.diamond(center.add(velocity.scale(t)), velocity, .035, .004, alpha * v.safety() * .46f, i * .21);
            }
        }
    }

    private static void foxFace(Surface s, Vec3 center, double size, float alpha, boolean glow, double phase) {
        Vec3 right = s.frame().right(), up = s.frame().up();
        Vec3 n = right.cross(up);
        double[][] outline = {{-.86,.04},{-.79,1},{-.23,.45},{0,.51},{.23,.45},{.79,1},{.86,.04},{.40,-.36},{0,-.70},{-.40,-.36},{-.86,.04}};
        double width = size * (glow ? .027 : .15);
        for (int i = 1; i < outline.length; i++) {
            Vec3 a = center.add(right.scale(outline[i - 1][0] * size)).add(up.scale(outline[i - 1][1] * size));
            Vec3 b = center.add(right.scale(outline[i][0] * size)).add(up.scale(outline[i][1] * size));
            s.curve(a, a.lerp(b, .5), b, n, width, alpha, phase + i * .017, glow, 3);
        }
        for (int side = -1; side <= 1; side += 2) {
            Vec3 a = center.add(right.scale(side * .57 * size)).add(up.scale(.08 * size));
            Vec3 b = center.add(right.scale(side * .13 * size)).add(up.scale(-.08 * size));
            s.curve(a, a.lerp(b, .5), b, n, width * (glow ? 1.25 : .8), alpha * .86f, phase, glow, 5);
        }
    }

    // shortcut: a host-supplied finisher event owns the round result; this client only renders its local tableau.
    private static void finisher(Surface s, Visual v, boolean glow) {
        double age = v.age(), spread = smooth(0, .75, age);
        float fade = (float)(smooth(0, .12, age) * (1 - smooth(1.60, 2.40, age)));
        Vec3 center = v.packet().position(), right = s.frame().right(), up = s.frame().up();
        Vec3 normal = right.cross(up);
        for (int i = 0; i < 3; i++) {
            double delay = i * .075, grow = smooth(delay, .85 + delay, age);
            double sign = i == 1 ? -1 : 1;
            Vec3 root = center.add(right.scale((i - 1) * .12)).add(up.scale(-.45));
            Vec3 control = center.add(right.scale(sign * (.55 + i * .15) * spread))
                    .add(up.scale(.35 + i * .17));
            Vec3 end = center.add(right.scale((i - 1) * .65 * grow))
                    .add(up.scale((1.2 + .15 * i) * grow));
            double width = (glow ? .014 : .22) * grow * (.25 + .75 * fade);
            s.curve(root, control, end, normal, width, fade * (glow ? .48f * v.safety() : .72f),
                    i * .33, glow, 22);
        }
        float crest = (float)(smooth(.60, .90, age) * (1 - smooth(1.45, 1.90, age)));
        foxFace(s, center.add(up.scale(.48)), .52, crest * (glow ? .70f * v.safety() : .68f), glow, .31);
        if (age > .78) {
            float moon = (float)(smooth(.78, 1.03, age) * (1 - smooth(1.32, 1.78, age)));
            Vec3 a = center.add(right.scale(-.58)).add(up.scale(.47));
            Vec3 c = center.add(up.scale(1.70));
            Vec3 b = center.add(right.scale(.62)).add(up.scale(.52));
            s.curve(a, c, b, normal, glow ? .012 : .055, moon * (glow ? .5f * v.safety() : .55f),
                    .64, glow, 22);
        }
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    private static Vec3 unit(Vec3 value, Vec3 fallback) {
        if (value.lengthSqr() >= 1e-12) return value.normalize();
        return fallback.lengthSqr() >= 1e-12 ? fallback.normalize() : UP;
    }

    private static double smooth(double lo, double hi, double value) {
        double t = Math.clamp((value - lo) / (hi - lo), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private FoxCombatFxClient() {}
}
