package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import dev.apexduet.hero.VantageAbilities;
import dev.apexduet.hero.VantageEffects;
import dev.apexduet.hero.VantageEffects.Packet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class VantageEffectsClient {
    private static final RenderType LIGHT = RenderTypes.entityTranslucentEmissive(Duet.id("textures/item/maggie_field.png"));
    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create(() -> "apexduet:vantage_world_fx");
    private static final Map<UUID, Beam> BEAMS = new HashMap<>();
    private static final Map<UUID, Jet> JETS = new HashMap<>();
    private static final List<Bullet> BULLETS = new ArrayList<>();
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static ClientLevel world;
    private static LocalRay localRay;

    private record Beam(Packet packet, Vec3 from, Vec3 to, long changed) {}
    private record Jet(Packet packet, long boostUntil) {}
    private record Bullet(Vec3 start, Vec3 end, boolean impact, long born, double duration) {}
    private record LocalRay(Player p, Vec3 eye, Vec3 dir, double time, VantageAbilities.AimTrace hit) {}
    private record RayVisual(Vec3 start, Vec3 end, boolean impact) {}
    private record RoundVisual(Bullet round, double age) {}
    private record JetVisual(Vec3 center, Vec3 back, Vec3 right, Vec3 exhaust, double phase, double power,
                             double boost) {}
    private record Frame(Vec3 camera, Vec3 right, Vec3 up, List<RayVisual> rays, List<RoundVisual> rounds,
                         List<JetVisual> jets) {}

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Packet.TYPE, (packet, ctx) -> {
            var level = ctx.client().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())) return;
            changeLevel(level);
            long now = level.getGameTime();
            switch (packet.kind()) {
                case VantageEffects.SHOT -> {
                    double distance = packet.origin().distanceTo(packet.end());
                    // Close hits still get several rendered frames; damage is resolved immediately by the server.
                    BULLETS.add(new Bullet(packet.origin(), packet.end(), packet.impact(), now,
                            Math.clamp(distance / 29, 2.1, 10.5)));
                    BEAMS.put(packet.owner(), new Beam(packet, packet.origin(), packet.end(), now));
                }
                case VantageEffects.BEAM -> {
                    Beam prev = BEAMS.get(packet.owner());
                    double t = prev == null ? 1 : Math.clamp((now - prev.changed()) * .5, 0, 1);
                    boolean snap = prev == null || prev.packet().entityId() != packet.entityId()
                            || packet.impact() != prev.packet().impact()
                            || prev.packet().end().distanceToSqr(packet.end()) > 100;
                    BEAMS.put(packet.owner(), new Beam(packet,
                            snap ? packet.origin() : prev.from().lerp(prev.packet().origin(), t),
                            snap ? packet.end() : prev.to().lerp(prev.packet().end(), t), now));
                }
                case VantageEffects.STOP -> BEAMS.remove(packet.owner());
                case VantageEffects.JET, VantageEffects.BOOST -> {
                    var old = JETS.get(packet.owner());
                    long boostEnd = packet.kind() == VantageEffects.BOOST ? packet.until() : old == null ? 0 : old.boostUntil();
                    JETS.put(packet.owner(), new Jet(packet, boostEnd));
                }
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> changeLevel(null));
        LevelExtractionEvents.END_EXTRACTION.register(VantageEffectsClient::extract);
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            Frame frame = ((FabricRenderState)(Object)ctx.levelState()).getData(FRAME);
            if (frame == null) return;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), LIGHT, (pose, vertices) -> {
                Surface s = new Surface(pose, vertices, frame.camera(), frame.right(), frame.up());
                for (var ray : frame.rays()) drawBeam(s, ray);
                for (var round : frame.rounds()) drawRound(s, round);
                for (var jet : frame.jets()) drawJet(s, jet);
            });
        });
    }

    private static void changeLevel(ClientLevel next) {
        if (world == next) return;
        world = next; BEAMS.clear(); JETS.clear(); BULLETS.clear(); localRay = null;
    }

    private static void extract(LevelExtractionContext ctx) {
        var level = ctx.level();
        changeLevel(level);
        long tick = level.getGameTime();
        BEAMS.values().removeIf(b -> b.packet().until() <= tick);
        BULLETS.removeIf(b -> tick - b.born() >= b.duration() + 4);
        JETS.values().removeIf(j -> Math.max(j.packet().until(), j.boostUntil()) <= tick);
        var state = (FabricRenderState)(Object)ctx.levelState();
        if (BEAMS.isEmpty() && BULLETS.isEmpty() && JETS.isEmpty()) {
            if (state.getData(FRAME) != null) state.setData(FRAME, null);
            localRay = null;
            return;
        }

        var cam = ctx.camera();
        Vec3 eye = cam.position(), right = new Vec3(cam.leftVector()).reverse(), screenUp = new Vec3(cam.upVector());
        float partial = ctx.deltaTracker().getGameTimeDeltaPartialTick(false);
        double time = tick + partial;
        var rays = new ArrayList<RayVisual>(BEAMS.size());
        for (var b : BEAMS.values()) {
            var msg = b.packet();
            if (!(level.getEntity(msg.entityId()) instanceof Player actor)
                    || !msg.owner().equals(actor.getUUID()) || !VantageAbilities.rifleDrawn(actor)) continue;
            double t = Math.clamp((time - b.changed()) * .5, 0, 1);
            Vec3 start = b.from().lerp(msg.origin(), t), end = b.to().lerp(msg.end(), t);
            boolean impact = msg.impact();
            if (!cam.isDetached() && cam.entity() == actor) {
                Vec3 dir = new Vec3(cam.forwardVector());
                // The local dot tracks the crosshair; static aim never raycasts more than once a tick.
                if (localRay == null || localRay.p() != actor || time - localRay.time() >= 1
                        || time - localRay.time() >= .28 && (localRay.dir().distanceToSqr(dir) > .00000001
                        || localRay.eye().distanceToSqr(eye) > .000001)) {
                    localRay = new LocalRay(actor, eye, dir, time, VantageAbilities.trace(actor, eye, dir));
                }
                var hit = localRay.hit();
                end = hit.point(); impact = hit.impact();
                start = VantageEffects.muzzle(eye, dir, cam.yRot(), actor.getMainArm() == HumanoidArm.LEFT,
                        VantageClient.scoped(), eye.distanceTo(end));
            }
            rays.add(new RayVisual(start, end, impact));
        }
        var rounds = new ArrayList<RoundVisual>(BULLETS.size());
        for (var b : BULLETS) rounds.add(new RoundVisual(b, Math.max(0, time - b.born())));
        var jets = new ArrayList<JetVisual>(JETS.size());
        for (var jet : JETS.values()) {
            var msg = jet.packet();
            Vec3 center = msg.origin(), travel = msg.end();
            Vec3 heading = travel.horizontal();
            if (heading.lengthSqr() < .02) heading = new Vec3(0, 0, 1);
            if (level.getEntity(msg.entityId()) instanceof Player actor && msg.owner().equals(actor.getUUID())) {
                if (!actor.isAlive() || actor.isSpectator()) continue;
                heading = Vec3.directionFromRotation(0, Mth.rotLerp(partial, actor.yBodyRotO, actor.yBodyRot));
                center = actor.getPosition(partial).add(0, actor.getBbHeight() * .62, 0);
            }
            Vec3 back = heading.horizontal().normalize().reverse();
            Vec3 side = UP.cross(back).normalize();
            Vec3 exhaust = travel.scale(-.70).add(back.scale(.72)).add(0, -.53, 0).normalize();
            double boost = Math.clamp((jet.boostUntil() - time) / 5., 0, 1);
            double power = Math.clamp((Math.max(msg.until(), jet.boostUntil()) - time) / 1.8, 0, 1);
            jets.add(new JetVisual(center.add(back.scale(.20)), back, side, exhaust,
                    (time % 24000) * 1.13 + (msg.entityId() & 15), power, boost));
        }
        state.setData(FRAME, new Frame(eye, right, screenUp, List.copyOf(rays), List.copyOf(rounds), List.copyOf(jets)));
    }

    // World-space doubles are rebased at the camera before converting to float, including on far-away builds.
    private record Surface(PoseStack.Pose pose, VertexConsumer v, Vec3 eye, Vec3 right, Vec3 up) {
        void vertex(Vec3 p, int color, float u, float w) {
            v.addVertex(pose, (float)(p.x-eye.x), (float)(p.y-eye.y), (float)(p.z-eye.z))
                    .setColor(color).setUv(u,w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0)
                    .setNormal(pose,0,1,0);
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int ab, int cd) {
            vertex(a, ab, .375f, .83333f); vertex(b, ab, .375f, .83333f);
            vertex(c, cd, .375f, .83333f); vertex(d, cd, .375f, .83333f);
        }

        Vec3 normal(Vec3 a, Vec3 b) {
            Vec3 n = b.subtract(a).cross(eye.subtract(a));
            return n.lengthSqr() < 1e-12 ? right : n.normalize();
        }

        void ribbon(Vec3 a, Vec3 b, double widthA, double widthB, int ca, int cb) {
            if (a.distanceToSqr(b) < .0000004) return;
            Vec3 n = normal(a, b), ra = n.scale(widthA), rb = n.scale(widthB);
            quad(a.subtract(ra), a.add(ra), b.add(rb), b.subtract(rb), ca, cb);
        }

        void spot(Vec3 p, double radius, int color) {
            Vec3 r = right.scale(radius), u = up.scale(radius);
            vertex(p.subtract(r).add(u), color, .5f/256, 64.5f/96);
            vertex(p.subtract(r).subtract(u), color, .5f/256, 95.5f/96);
            vertex(p.add(r).subtract(u), color, 63.5f/256, 95.5f/96);
            vertex(p.add(r).add(u), color, 63.5f/256, 64.5f/96);
        }
    }

    private static void drawBeam(Surface s, RayVisual r) {
        Vec3 a = r.start(), b = r.end();
        double da = a.distanceTo(s.eye()), db = b.distanceTo(s.eye());
        double wa = Math.clamp(.007 + da*.00066, .011, .18), wb = Math.clamp(.007 + db*.00066, .011, .18);
        s.ribbon(a,b,wa*3.3,wb*3.3,0x38fc3a14,0x4cff3d16);
        s.ribbon(a,b,wa,wb,0xbafa411a,0xddff632a);
        s.ribbon(a,b,wa*.36,wb*.36,0x99ffb16a,0xcfffc799);
        if (r.impact()) {
            // Lift the billboard toward the viewer a fraction to avoid z-fighting at a solid block face.
            b = b.add(s.eye().subtract(b).normalize().scale(.025));
            double radius = Math.clamp(.063 + db*.00145, .065, .45);
            s.spot(b,radius*1.85,0xc6ff4217); s.spot(b,radius*.65,0xffffe49a);
        }
    }

    private static void drawRound(Surface s, RoundVisual r) {
        var b = r.round(); Vec3 offset = b.end().subtract(b.start());
        double length = offset.length(), age = r.age(), duration = b.duration();
        if (length < .04) return;
        Vec3 dir = offset.scale(1./length);
        if (age < duration + .7) {
            double head = Math.min(length, length*(age+.16)/duration);
            double tail = Math.clamp(head - Math.min(4.5,length*.43), 0, length);
            if (age > duration) tail = Math.max(tail, length*(age-duration)/.7);
            Vec3 tip = b.start().add(dir.scale(head)), wake = b.start().add(dir.scale(tail));
            double dist = tip.distanceTo(s.eye()), width = Math.clamp(.026 + .001*dist, .037, .21);
            Vec3 shoulder = tip.subtract(dir.scale(Math.min(head-tail, Math.max(.24, width*5.5))));
            s.ribbon(wake,tip,width*.18,width*2.5,0x0fff6423,0xaaff9d39);
            s.ribbon(wake,shoulder,width*.2,width*.72,0x25ff8c3c,0xfffdd987);
            s.ribbon(shoulder,tip,width*1.15,width*.15,0xffffd56b,0xfffffff5);
            s.spot(tip,width*1.95,0xffffefb2);
        }
        if (b.impact() && age >= duration && age < duration+3.5) {
            double f = (age-duration)/3.5;
            double radius = Math.clamp(.14+b.end().distanceTo(s.eye())*.0018,.14,.62);
            s.spot(b.end().add(s.eye().subtract(b.end()).normalize().scale(.033)),radius*(.7+f),
                    alpha(0xffc375,.98*(1-f)*(1-f)));
        }
    }

    private static void drawJet(Surface s, JetVisual jet) {
        for (int sign : new int[]{-1, 1}) {
            Vec3 base = jet.center().add(jet.right().scale(sign*.175));
            Vec3 ax = jet.exhaust(), side = jet.right();
            Vec3 cross = ax.cross(side).normalize();
            Vec3 radial = cross.cross(ax).normalize();
            double wave = Math.sin(jet.phase() + sign*1.6);
            double length = (.76+.095*wave+.46*jet.boost())*jet.power();
            double width = (.074+.026*jet.boost())*jet.power();
            double curve = sign * (.07+.036*wave);
            int segments = 5;
            Vec3 belly = base.add(ax.scale(length*.34)), neck = base.add(ax.scale(length*.76)).add(side.scale(curve*.42));
            Vec3 tip = base.add(ax.scale(length)).add(side.scale(curve));
            int source = alpha(0xffe1a2,.95*jet.power()), middle = alpha(0xff8e36,.86*jet.power());
            int ember = alpha(0xf54e1a,.38*jet.power()), transparent = 0x00ff4a17;
            for (int i=0; i<segments; i++) {
                double t0 = Math.PI*2*i/segments, t1 = Math.PI*2*(i+1)/segments;
                Vec3 d0 = radial.scale(Math.cos(t0)*width).add(cross.scale(Math.sin(t0)*width));
                Vec3 d1 = radial.scale(Math.cos(t1)*width).add(cross.scale(Math.sin(t1)*width));
                s.quad(base.add(d0.scale(.68)),base.add(d1.scale(.68)),belly.add(d1),belly.add(d0),source,middle);
                s.quad(belly.add(d0),belly.add(d1),neck.add(d1.scale(.42)),neck.add(d0.scale(.42)),middle,ember);
                s.quad(neck.add(d0.scale(.42)),neck.add(d1.scale(.42)),tip,tip,ember,transparent);
            }
            s.ribbon(base,base.add(ax.scale(length*.63)),width*.55,width*.09,
                    alpha(0xf3ffff,.96*jet.power()),alpha(0xffd78b,.85*jet.power()));
            s.spot(base,width*1.9,alpha(0xffc781,.9*jet.power()));
        }
    }

    private static int alpha(int rgb, double strength) {
        return (int)Math.round(255 * Math.clamp(strength, 0, 1)) << 24 | rgb;
    }
    private VantageEffectsClient() {}
}
