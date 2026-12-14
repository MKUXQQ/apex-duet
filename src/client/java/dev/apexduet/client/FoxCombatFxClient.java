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
        film = material("fox_combat_film", "FOX_INK", BlendFunction.TRANSLUCENT);
        light = material("fox_combat_light", "FOX_LIGHT", BlendFunction.LIGHTNING);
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

    private static RenderType material(String name, String define, BlendFunction blend) {
        var pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET,
                        RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Duet.id("pipeline/" + name))
                .withVertexShader(Duet.id("core/fox_blade_texture"))
                .withFragmentShader(Duet.id("core/fox_combat"))
                .withShaderDefine(define)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(blend)).withCull(false).build());
        return dev.apexduet.client.mixin.RenderTypeInvoker.apexduet$create(name, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Duet.id("textures/item/fox_combat.png"))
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
            float safety = (float)((.65 + .35 * smooth(.035, .075, radial)) * smooth(.08, .72, depth));
            visible.add(new Visual(burst.packet(), Math.max(0, (now - burst.born()) * .05), safety));
        }
        state.setData(FRAME, visible.isEmpty() ? null : new Frame(eye, right, up, List.copyOf(visible)));
    }

    private enum Brush { MASK, CUT, SPARK, FIRE }

    private record Surface(PoseStack.Pose pose, VertexConsumer vertices, Frame frame) {
        private void vertex(Vec3 point, double u, double v, int age, int opacity) {
            Vec3 local = point.subtract(frame.camera());
            vertices.addVertex(pose, (float)local.x, (float)local.y, (float)local.z)
                    .setUv((float)u, (float)v).setColor(255, age, 255, opacity);
        }

        // Four independent tiles, each with its own clear gutter. Y points to the tip of a brush.
        void brush(Brush brush, Vec3 center, Vec3 x, Vec3 y, double width, double height,
                   double alpha, double time) {
            int opacity = Math.clamp((int)Math.round(255 * alpha), 0, 255);
            if (opacity == 0 || width <= 0 || height <= 0) return;
            int age = Math.clamp((int)Math.round(255 * time), 0, 255);
            double u = (brush.ordinal() % 2) * .5, v = (brush.ordinal() / 2) * .5;
            Vec3 dx = x.scale(.5 * width), dy = y.scale(.5 * height);
            vertex(center.subtract(dx).add(dy), u, v, age, opacity);
            vertex(center.subtract(dx).subtract(dy), u, v + .5, age, opacity);
            vertex(center.add(dx).subtract(dy), u + .5, v + .5, age, opacity);
            vertex(center.add(dx).add(dy), u + .5, v, age, opacity);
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
        double t = v.age() / duration(p.kind());
        double expansion = 1 - Math.pow(1 - t, 3);
        double fade = 1 - smooth(.12, 1, t);
        Vec3 n = unit(p.normal(), s.frame().camera().subtract(p.position()));
        Vec3 side = unit(Math.abs(n.y) > .999 ? new Vec3(1, 0, 0) : UP.cross(n), s.frame().right());
        Vec3 rise = n.cross(side).normalize();
        Vec3 center = p.position().add(n.scale(.014));
        double alpha = fade * (glow ? .92 : 1.0) * v.safety();
        double span = (wall ? .51 : .43) * (.55 + .45 * expansion);
        double width = (wall ? .080 : .114) * (.36 + .64 * fade);
        double angle = .46 + ((p.tick() + p.attackerId()) & 3) * .058;
        Vec3 axis = side.scale(Math.cos(angle)).add(rise.scale(Math.sin(angle)));
        Vec3 tangent = axis.cross(n);
        s.brush(Brush.CUT, center, tangent, axis, width, span, alpha, t);
        if (!wall) s.brush(Brush.CUT, center.add(n.scale(.002)), axis.reverse(), tangent,
                width * .71, span * .72, alpha * .75, t);
        if (!glow) return;
        double flash = 1 - smooth(.08, .53, t);
        s.brush(Brush.SPARK, center, s.frame().right(), s.frame().up(), .30, .19, flash * v.safety(), t);
        for (int i = 0; i < (wall ? 6 : 4); i++) {
            double direction = i * 2.399963 + ((p.attackerId() + p.tick()) & 7) * .31;
            Vec3 velocity = n.scale(.31 + i * .052).add(side.scale(Math.cos(direction) * (.87 + .075 * i)))
                    .add(rise.scale(Math.sin(direction) * .83 + .36));
            Vec3 point = center.add(velocity.scale(v.age())).add(0, -1.34 * v.age() * v.age(), 0);
            Vec3 trail = unit(velocity.add(0, -2.68 * v.age(), 0), rise);
            Vec3 across = unit(trail.cross(s.frame().camera().subtract(point)), s.frame().right());
            s.brush(Brush.CUT, point, across, trail, .023, (.045 + .011 * (i % 4)) * (.35 + .65 * fade),
                    alpha * smooth(0, .16, t), t);
        }
    }

    private static void kill(Surface s, Visual v, boolean glow) {
        double t = v.age() / duration(FoxCombatEffects.KILL);
        double fade = smooth(0, .0875, t) * (1 - smooth(.325, 1, t));
        double alpha = fade * (glow ? .85 : .98) * v.safety();
        Vec3 center = v.packet().position().add(0, .16 * smooth(0, 1, t), 0);
        Vec3 right = s.frame().right(), up = s.frame().up();
        double size = .68 * (.70 + .34 * smooth(0, .22, t) - .04 * smooth(.22, .46, t));
        s.brush(Brush.MASK, center, right, up, size, size, alpha, t);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 wisp = center.add(right.scale(side * (.20 + .20 * t))).add(up.scale(-.12 + .36 * t));
            s.brush(Brush.FIRE, wisp, right.scale(side), up, .103, .22 * (.60 + .40 * fade),
                    alpha * .66 * smooth(.06, .30, t), t);
        }
    }

    // The larger tableau only follows the host's explicit end-of-round event.
    private static void finisher(Surface s, Visual v, boolean glow) {
        double age = v.age(), t = age / duration(FoxCombatEffects.FINISHER);
        double fade = smooth(0, .12, age) * (1 - smooth(1.60, 2.40, age));
        double alpha = fade * (glow ? .77 : .91) * v.safety();
        Vec3 center = v.packet().position(), right = s.frame().right(), up = s.frame().up();
        for (int side = -1; side <= 1; side += 2) {
            Vec3 outward = right.scale(side);
            for (int i = 0; i < 3; i++) {
                double start = i * .075 + (side > 0 ? .04 : 0), grow = smooth(start, .85 + start, age);
                double lift = smooth(1.30 + start, 2.40, age);
                double wave = 4.9 * age + i * 1.71 + side * .61;
                double reach = (.32 + i * .27 + .093 * Math.sin(wave)) * grow;
                double height = (1.91 - .29 * i + .14 * Math.cos(wave)) * grow * (1 - .46 * lift);
                Vec3 base = center.add(up.scale(-.45 + .84 * lift + .08 * i))
                        .add(outward.scale(.09 * i * grow));
                Vec3 tip = base.add(outward.scale(reach)).add(up.scale(height));
                Vec3 axis = unit(tip.subtract(base), up);
                Vec3 cross = outward.scale(axis.dot(up)).subtract(up.scale(axis.dot(outward)));
                s.brush(Brush.FIRE, base.lerp(tip, .5), cross, axis, (.79 - .05 * i) * grow,
                        tip.distanceTo(base), alpha * (.54 + .11 * i) * grow, t * .84 + i * .06 + side * .03);
            }
        }
        double progress = Math.clamp((age - .60) / 1.30, 0, 1);
        double crest = smooth(.60, .90, age) * (1 - smooth(1.45, 1.90, age));
        Vec3 focus = center.add(up.scale(.45 + .12 * progress));
        double size = .93 + .17 * smooth(.60, .96, age);
        s.brush(Brush.MASK, focus, right, up, size, size, alpha * crest, progress);
        if (glow) {
            for (int i = 0; i < 7; i++) {
                double a = i * 2.399963 + .86 * t, radius = (.50 + .08 * (i % 3)) * smooth(.17, .94, age);
                Vec3 spark = focus.add(right.scale(radius * Math.cos(a))).add(up.scale(radius * Math.sin(a) + .39 * t));
                double glint = Math.pow(.5 + .5 * Math.sin(age * 9 + 1.72 * i), 3);
                s.brush(Brush.SPARK, spark, right, up, .16, .23, alpha * glint * smooth(.35, .87, age), t);
            }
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
