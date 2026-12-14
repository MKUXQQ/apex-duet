package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.Duet;
import dev.apexduet.hero.PathfinderAbilities;
import dev.apexduet.hero.PathfinderAbilities.CablePacket;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Draws the server-authoritative Pathfinder tether and deployed Zipline as continuous cables. */
public final class PathfinderCableClient {
    private static final double VIEW_RANGE_SQUARED = 192.0 * 192.0;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final RenderType ZIPLINE_CABLE = RenderTypes.entityCutout(
            Duet.id("textures/effect/pathfinder_zipline_cable_col.png"));
    private static final RenderType ZIPLINE_ENERGIZED = RenderTypes.entityCutout(
            Duet.id("textures/effect/pathfinder_zipline_cable_energized.png"));
    private static final RenderType ZIPLINE_GLOW = RenderTypes.energySwirl(
            Duet.id("textures/effect/pathfinder_zipline_cable_energized.png"), 0f, 0f);
    private static final RenderType GRAPPLE_CABLE = RenderTypes.entityCutout(
            Duet.id("textures/effect/pathfinder_grapple_cable_col.png"));
    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create(() -> "apexduet:pathfinder_cables");
    private static final Map<UUID, CablePacket> GRAPPLES = new HashMap<>();
    private static final Map<Long, CablePacket> ZIPLINES = new HashMap<>();
    private static ClientLevel world;
    private static CablePacket ride;
    private static long releasedRide = -1;

    private record Visual(Vec3 start, Vec3 end, double sag, boolean zipline, int light, boolean energized) {}
    private record Prop(Vec3 point, Vec3 direction, float age, boolean stand, int light) {}
    private record Frame(Vec3 camera, Vec3 right, Vec3 up, List<Visual> cables, List<Prop> props) {}

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(CablePacket.TYPE, (packet, context) -> {
            ClientLevel level = context.client().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())) return;
            changeLevel(level);
            switch (packet.kind()) {
                case PathfinderAbilities.GRAPPLE_CABLE_START -> GRAPPLES.put(packet.owner(), packet);
                case PathfinderAbilities.GRAPPLE_CABLE_STOP -> GRAPPLES.remove(packet.owner());
                case PathfinderAbilities.ZIPLINE_CABLE_ADD -> ZIPLINES.put(packet.lineId(), packet);
                case PathfinderAbilities.ZIPLINE_CABLE_REMOVE -> ZIPLINES.remove(packet.lineId());
                case PathfinderAbilities.ZIPLINE_RIDE_UPDATE -> {
                    if (packet.lineId() != releasedRide) ride = packet;
                }
                case PathfinderAbilities.ZIPLINE_RIDE_STOP -> {
                    ride = null;
                    releasedRide = -1;
                    if (context.client().player != null) context.client().player.setNoGravity(false);
                }
                default -> { }
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> changeLevel(null));
        LevelExtractionEvents.END_EXTRACTION.register(PathfinderCableClient::extract);
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            Frame frame = ((FabricRenderState)(Object)context.levelState()).getData(FRAME);
            if (frame == null) return;
            for (int pass = 0; pass < 3; pass++) {
                boolean zipline = pass != 0, energized = pass == 2;
                if (frame.cables().stream().noneMatch(cable -> cable.zipline() == zipline && cable.energized() == energized)) continue;
                context.submitNodeCollector().order(1).submitCustomGeometry(context.poseStack(),
                        energized ? ZIPLINE_ENERGIZED : zipline ? ZIPLINE_CABLE : GRAPPLE_CABLE, (pose, vertices) -> {
                            Surface surface = new Surface(pose, vertices, frame);
                            for (Visual cable : frame.cables())
                                if (cable.zipline() == zipline && cable.energized() == energized) draw(surface, cable);
                        });
            }
            if (frame.cables().stream().anyMatch(Visual::energized))
                context.submitNodeCollector().order(2).submitCustomGeometry(context.poseStack(), ZIPLINE_GLOW, (pose, vertices) -> {
                    Surface surface = new Surface(pose, vertices, frame, true);
                    for (Visual cable : frame.cables()) if (cable.energized()) draw(surface, cable);
                });
            for (Prop prop : frame.props()) {
                if (prop.stand()) PathfinderNativeProps.stand(context.poseStack(), context.submitNodeCollector(),
                        frame.camera(), prop.point(), prop.direction(), prop.age(), prop.light());
                else PathfinderNativeProps.hook(context.poseStack(), context.submitNodeCollector(), frame.camera(),
                        prop.point(), prop.direction(), prop.light());
            }
        });
    }

    private static void changeLevel(ClientLevel next) {
        if (world == next) return;
        world = next;
        GRAPPLES.clear();
        ZIPLINES.clear();
        ride = null;
        releasedRide = -1;
    }

    public static boolean nearZipline(Vec3 position, double range) {
        double limit = range * range;
        for (CablePacket cable : ZIPLINES.values())
            if (distanceToSegmentSqr(position, cable.from(), cable.to()) <= limit) return true;
        return false;
    }

    public static boolean canGrabZipline(Player player) {
        if (player == null) return false;
        if (ride != null) return true;
        for (CablePacket line : ZIPLINES.values())
            if (Double.isFinite(PathfinderAbilities.ziplineAimScore(player.getEyePosition(), player.getLookAngle(),
                    line.from(), line.to()))) return true;
        return false;
    }

    /** Runs inside local Player.travel, so walking/gravity cannot overwrite cable movement. */
    public static boolean travel(LocalPlayer player) {
        if (ride == null) return false;
        Minecraft client = Minecraft.getInstance();
        if (world != player.level() || world.getGameTime() > ride.expiresAt()
                || client.options.keyShift.isDown() || client.options.keyJump.isDown()) {
            releasedRide = ride.lineId();
            ride = null;
            player.setNoGravity(false);
            return false;
        }
        var step = PathfinderAbilities.ziplineStep(ride.from(), ride.to(), player.position(),
                player.getBbHeight(), ride.ropeLength());
        Vec3 movement = step.feet().subtract(player.position());
        player.setNoGravity(true);
        player.setOnGround(false);
        player.move(MoverType.SELF, movement);
        player.setDeltaMovement(step.velocity());
        player.fallDistance = 0;
        boolean blocked = player.position().distanceToSqr(step.feet()) > .04;
        if (step.finished() || blocked) {
            releasedRide = ride.lineId();
            ride = null;
            player.setNoGravity(false);
            if (ClientPlayNetworking.canSend(dev.apexduet.hero.HeroNetwork.Action.TYPE))
                ClientPlayNetworking.send(new dev.apexduet.hero.HeroNetwork.Action(
                        dev.apexduet.hero.HeroNetwork.PATHFINDER_ZIPLINE_GRAB));
        }
        return true;
    }

    public static void constrainGrapple(LocalPlayer player) {
        CablePacket rope = GRAPPLES.get(player.getUUID());
        if (rope == null || rope.ropeLength() <= 0 || ride != null) return;
        Minecraft client = Minecraft.getInstance();
        Vec3 input = PathfinderAbilities.directionalInput(client.options.keyUp.isDown(), client.options.keyDown.isDown(),
                client.options.keyLeft.isDown(), client.options.keyRight.isDown(), player.getYRot());
        Vec3 center = player.position().add(0, player.getBbHeight() * .62, 0);
        double elapsed = Math.max(0, world.getGameTime() - rope.createdAt());
        double length = Math.max(.45, rope.ropeLength() - elapsed * .045);
        var step = PathfinderAbilities.grapplePullStep(rope.to(), center, player.getDeltaMovement(), player.getLookAngle(), input, length);
        if (step.correction().lengthSqr() > 1e-8) player.move(MoverType.SELF, step.correction());
        player.setDeltaMovement(step.velocity());
        player.fallDistance = 0;
    }

    /** True while the server has an active Pathfinder grapple cable for this player. */
    public static boolean grappling(Player player) {
        return player != null && GRAPPLES.containsKey(player.getUUID());
    }

    /** Server-timestamped grapple age used to keep the fire and attached poses in order. */
    public static float grappleAge(Player player, float partial) {
        if (player == null || world == null) return -1f;
        CablePacket packet = GRAPPLES.get(player.getUUID());
        if (packet == null) return -1f;
        return Math.max(0f, (float)((world.getGameTime() + Math.clamp(partial, 0f, 1f))
                - packet.lineId()) * .05f);
    }

    private static void extract(LevelExtractionContext context) {
        ClientLevel level = context.level();
        changeLevel(level);
        double time = level.getGameTime() + context.deltaTracker().getGameTimeDeltaPartialTick(false);
        long tick = level.getGameTime();
        GRAPPLES.values().removeIf(packet -> packet.expiresAt() <= tick
                || !(level.getPlayerByUUID(packet.owner()) instanceof Player owner) || !owner.isAlive());
        ZIPLINES.values().removeIf(packet -> packet.expiresAt() <= tick);
        var state = (FabricRenderState)(Object)context.levelState();
        if (GRAPPLES.isEmpty() && ZIPLINES.isEmpty()) {
            state.setData(FRAME, null);
            return;
        }

        var camera = context.camera();
        Vec3 eye = camera.position();
        Vec3 right = new Vec3(camera.leftVector()).reverse();
        Vec3 up = new Vec3(camera.upVector());
        float partial = context.deltaTracker().getGameTimeDeltaPartialTick(false);
        var cables = new ArrayList<Visual>(GRAPPLES.size() + ZIPLINES.size());
        var props = new ArrayList<Prop>();
        for (CablePacket packet : GRAPPLES.values()) {
            if (!(level.getPlayerByUUID(packet.owner()) instanceof Player owner)) continue;
            int light = lightAt(level, packet.to());
            if (packet.ropeLength() < 0) {
                addIfVisible(cables, eye, new Visual(leftWrist(owner, partial), packet.to(), 0, false, light, false));
            } else {
                Vec3 from = leftWrist(owner, partial);
                double distance = from.distanceTo(packet.to());
                double slack = Math.max(0, packet.ropeLength() - distance);
                addIfVisible(cables, eye, new Visual(from, packet.to(), Math.min(.65, slack * .16), false, light, false));
            }
            if (eye.distanceToSqr(packet.to()) < VIEW_RANGE_SQUARED)
                props.add(new Prop(packet.to(), packet.to().subtract(packet.from()), 0, false, light));
        }
        for (CablePacket packet : ZIPLINES.values()) {
            double flight = smooth(0, 6, time - packet.createdAt());
            Vec3 end = packet.from().lerp(packet.to(), flight);
            double distance = packet.from().distanceTo(end);
            int light = lightAt(level, packet.from());
            addIfVisible(cables, eye, new Visual(packet.from(), end, 0, true, light,
                    PathfinderAbilities.energized(packet.createdAt(), tick)));
            float age = Math.max(0, (float)(time - packet.createdAt()) * .05f);
            if (eye.distanceToSqr(packet.from()) < VIEW_RANGE_SQUARED)
                props.add(new Prop(packet.from(), end.subtract(packet.from()), age, true, light));
            if (eye.distanceToSqr(packet.to()) < VIEW_RANGE_SQUARED)
                props.add(new Prop(packet.to(), packet.from().subtract(packet.to()), age, true, lightAt(level, packet.to())));
        }
        state.setData(FRAME, cables.isEmpty() ? null : new Frame(eye, right, up, List.copyOf(cables), List.copyOf(props)));
    }

    private static int lightAt(ClientLevel level, Vec3 point) {
        var pos = net.minecraft.core.BlockPos.containing(point);
        return (level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos) << 4)
                | (level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos) << 20);
    }

    private static Vec3 leftWrist(Player player, float partial) {
        Minecraft client = Minecraft.getInstance();
        if (player == client.player && client.options.getCameraType().isFirstPerson()) {
            var wrist = PathfinderNativeProps.grappleWrist(player, partial);
            if (wrist != null) {
                Vec3 forward = player.getViewVector(partial);
                Vec3 right = new Vec3(-Math.cos(Math.toRadians(player.getYRot())), 0,
                        -Math.sin(Math.toRadians(player.getYRot())));
                Vec3 up = right.cross(forward).normalize();
                double x = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -wrist.x : wrist.x;
                return player.getEyePosition(partial).add(right.scale(x)).add(up.scale(wrist.y)).add(forward.scale(-wrist.z));
            }
        }
        Vec3 position = player.getPosition(partial);
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        Vec3 forward = Vec3.directionFromRotation(0, bodyYaw);
        Vec3 right = forward.cross(UP).normalize();
        return position.add(0, player.getBbHeight() * .69, 0)
                .subtract(right.scale(.23)).add(forward.scale(.11));
    }

    private static void addIfVisible(List<Visual> cables, Vec3 camera, Visual cable) {
        if (cable.start().distanceToSqr(camera) > VIEW_RANGE_SQUARED
                && cable.end().distanceToSqr(camera) > VIEW_RANGE_SQUARED
                && distanceToSegmentSqr(camera, cable.start(), cable.end()) > VIEW_RANGE_SQUARED) return;
        cables.add(cable);
    }

    private static void draw(Surface surface, Visual cable) {
        Vec3 delta = cable.end().subtract(cable.start());
        double length = delta.length();
        if (length < .01) return;
        double radius = cable.zipline() ? .022 : .0108;
        if (surface.glow()) radius += .002;
        // The original 64x128 texture repeats at twice the circumference along the cable.
        int steps = Math.clamp((int)Math.ceil(length / (4 * Math.PI * radius)), 1, 2048);
        Vec3 previous = point(cable, 0);
        for (int i = 1; i <= steps; i++) {
            double t = i / (double)steps;
            Vec3 next = point(cable, t);
            Vec3 tangent = next.subtract(previous).normalize();
            Vec3 side = tangent.cross(Math.abs(tangent.y) > .99 ? new Vec3(1, 0, 0) : UP).normalize();
            Vec3 vertical = tangent.cross(side).normalize();
            for (int face = 0; face < 8; face++) {
                double a = face * Math.PI / 4, b = (face + 1) * Math.PI / 4;
                Vec3 normalA = side.scale(Math.cos(a)).add(vertical.scale(Math.sin(a)));
                Vec3 normalB = side.scale(Math.cos(b)).add(vertical.scale(Math.sin(b)));
                surface.vertex(previous.add(normalA.scale(radius)), face / 8f, 0, normalA, cable.light());
                surface.vertex(previous.add(normalB.scale(radius)), (face + 1) / 8f, 0, normalB, cable.light());
                surface.vertex(next.add(normalB.scale(radius)), (face + 1) / 8f, 1, normalB, cable.light());
                surface.vertex(next.add(normalA.scale(radius)), face / 8f, 1, normalA, cable.light());
            }
            previous = next;
        }
    }

    private static Vec3 point(Visual cable, double t) {
        double droop = 4 * t * (1 - t) * cable.sag();
        return cable.start().lerp(cable.end(), t).add(0, -droop, 0);
    }

    private static double smooth(double low, double high, double value) {
        double t = Math.clamp((value - low) / (high - low), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static double distanceToSegmentSqr(Vec3 point, Vec3 from, Vec3 to) {
        Vec3 span = to.subtract(from);
        double t = span.lengthSqr() < 1e-8 ? 0 : Math.clamp(point.subtract(from).dot(span) / span.lengthSqr(), 0, 1);
        return point.distanceToSqr(from.add(span.scale(t)));
    }

    private record Surface(PoseStack.Pose pose, VertexConsumer vertices, Frame frame, boolean glow) {
        Surface(PoseStack.Pose pose, VertexConsumer vertices, Frame frame) { this(pose, vertices, frame, false); }
        void vertex(Vec3 point, float u, float v, Vec3 normal, int light) {
            Vec3 local = point.subtract(frame.camera());
            vertices.addVertex(pose, (float)local.x, (float)local.y, (float)local.z)
                    .setColor(glow ? 0xFF2299FF : 0xFFFFFFFF).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(glow ? 0xF000F0 : light).setNormal(pose, (float)normal.x, (float)normal.y, (float)normal.z);
        }
    }

    private PathfinderCableClient() {}
}
