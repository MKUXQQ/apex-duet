package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.apexduet.client.HeroModelAssets.Bone;
import dev.apexduet.client.HeroModelAssets.HeroModel;
import dev.apexduet.client.HeroModelAssets.Mesh;
import dev.apexduet.hero.HeroModelPreference;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.Heroes;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Submits the selected Apex body mesh in the vanilla avatar body slot. */
public final class HeroAvatarRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Apex Duet Hero Models");
    static final float MODEL_SCALE = 1.8f / 75.0f;
    private static final float VANILLA_AVATAR_SCALE = 0.9375f;
    private static final Map<String, Rig> RIGS = new HashMap<>();
    private static final Map<Identifier, RenderType> EMISSIVE_MATERIALS = new HashMap<>();
    private static final java.util.Set<String> REPORTED_ERRORS = new java.util.HashSet<>();

    private HeroAvatarRenderer() {}

    /** Native ability props use the same weighted mesh path as the hero bodies. */
    static void submitNative(HeroModel model, Matrix4f[] pose, PoseStack stack, SubmitNodeCollector out, int light) {
        Rig rig = RIGS.computeIfAbsent(model.id(), ignored -> new Rig(model));
        for (int i = 0; i < rig.local.length; i++) rig.local[i].set(pose == null ? rig.bindLocal[i] : pose[i]);
        rig.updateGlobal();
        for (int i = 0; i < rig.skin.length; i++) {
            rig.global[i].mul(rig.inverseBind[i], rig.skin[i]);
            rig.skin[i].normal(rig.normal[i]);
        }
        for (Mesh mesh : model.meshes())
            submitMesh(stack, out, mesh, skin(mesh, rig.skin, rig.normal), RenderTypes.entityCutout(mesh.texture()),
                    shadeAlbedoTint(0xFFFFFFFF), OverlayTexture.NO_OVERLAY, light);
    }

    public static boolean submit(AvatarRenderState state, PoseStack poses, SubmitNodeCollector collector,
                                 RenderType bodyType, int light, int overlay, int tint, int outlineColor) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(minecraft.level.getEntity(state.id) instanceof Player player)
                || state.isSpectator || !HeroModelPreference.enabled(player)) return false;
        int legend = selectedLegend(player);
        if (legend == HeroState.NONE) return false;

        HeroModel model;
        try {
            model = HeroModelAssets.forLegend(legend);
        } catch (IOException | RuntimeException failure) {
            String key = "load:" + legend;
            if (REPORTED_ERRORS.add(key)) LOGGER.error("Unable to load selected Apex hero model", failure);
            return false;
        }

        try {
            Rig rig = RIGS.computeIfAbsent(model.id(), ignored -> new Rig(model));
            float partialTick = Math.clamp(state.ageInTicks - player.tickCount, 0f, 1f);
            rig.animate(model, state, partialTick);
            int modelLight = ambientLightFloor(light);
            boolean crouching = HeroAnimationAssets.crouchRequested(state.isCrouching, player.isShiftKeyDown());
            poses.pushPose();
            try {
                orientAtPlayerFeet(poses, crouching);
                for (Mesh mesh : model.meshes()) {
                    // These two native reflection shells have black placeholder albedo and no
                    // depth prepass. Leave the iris or the emissive optic underneath visible.
                    if ("wraith_base_eyecornea".equals(mesh.material())
                            || "pathfinder_base_lens".equals(mesh.material())) continue;
                    float[] vertices = skin(mesh, rig.skin, rig.normal);
                    if (!bodyType.isOutline()) {
                        boolean opaquePlayer = !state.isInvisibleToPlayer && (tint >>> 24) == 255;
                        RenderType material = opaquePlayer && !"wraith_base_eyeshadow".equals(mesh.material())
                                ? RenderTypes.entityCutout(mesh.texture())
                                : RenderTypes.entityTranslucent(mesh.texture());
                        submitMesh(poses, collector, mesh, vertices, material, shadeAlbedoTint(tint), overlay, modelLight);
                        if (opaquePlayer && mesh.emission() != null) {
                            // At zero UV offset this is the vanilla unlit additive entity pass.
                            RenderType emission = EMISSIVE_MATERIALS.computeIfAbsent(mesh.emission(),
                                    texture -> RenderTypes.energySwirl(texture, 0f, 0f));
                            submitMesh(poses, collector, mesh, vertices, emission, tint, overlay, modelLight);
                        }
                    }
                    if (outlineColor != 0 || bodyType.isOutline()) {
                        submitMesh(poses, collector, mesh, vertices, RenderTypes.outline(mesh.texture()),
                                outlineColor, overlay, modelLight);
                    }
                }
            } finally {
                poses.popPose();
            }
            if (!bodyType.isOutline()) PathfinderNativeProps.equipped(state, poses, collector, modelLight);
            return true;
        } catch (RuntimeException failure) {
            String key = "render:" + model.id();
            if (REPORTED_ERRORS.add(key)) LOGGER.error("Unable to submit Apex hero model " + model.id(), failure);
            return false;
        }
    }

    /** Submit a vanilla held item at the selected Apex skeleton's hand socket. */
    public static boolean submitHeldItem(AvatarRenderState state, ItemStackRenderState itemState,
                                         SubmitNodeCollector collector, HumanoidArm arm,
                                         PoseStack poses, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(minecraft.level.getEntity(state.id) instanceof Player player)
                || state.isSpectator || !HeroModelPreference.enabled(player)) return false;
        int legend = selectedLegend(player);
        if (legend == HeroState.NONE) return false;

        HeroModel model;
        try {
            model = HeroModelAssets.forLegend(legend);
        } catch (IOException | RuntimeException failure) {
            String key = "held-item-load:" + legend;
            if (REPORTED_ERRORS.add(key)) LOGGER.error("Unable to load selected Apex hero model for held item", failure);
            return false;
        }

        try {
            Rig rig = RIGS.computeIfAbsent(model.id(), ignored -> new Rig(model));
            float partialTick = Math.clamp(state.ageInTicks - player.tickCount, 0f, 1f);
            rig.animate(model, state, partialTick);
            int hand = model.boneIndex(arm == HumanoidArm.RIGHT ? "ja_r_propHand" : "ja_l_propHand");
            if (hand < 0) return false;
            poses.pushPose();
            try {
                orientAtPlayerFeet(poses,
                        HeroAnimationAssets.crouchRequested(state.isCrouching, player.isShiftKeyDown()));
                applyBonePose(poses, rig.global[hand]);
                float modelUnitsToBlocks = 1f / MODEL_SCALE;
                poses.scale(modelUnitsToBlocks, modelUnitsToBlocks, modelUnitsToBlocks);
                itemState.submit(poses, collector, ambientLightFloor(light), OverlayTexture.NO_OVERLAY, 0);
            } finally {
                poses.popPose();
            }
            return true;
        } catch (RuntimeException failure) {
            String key = "held-item-render:" + model.id();
            if (REPORTED_ERRORS.add(key)) LOGGER.error("Unable to submit held item for Apex hero model " + model.id(), failure);
            return false;
        }
    }

    /** Return the selected hero's prop-hand socket in entity-root coordinates. */
    public static boolean propHandTransform(AvatarRenderState state, HumanoidArm arm, Matrix4f output) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(minecraft.level.getEntity(state.id) instanceof Player player)
                || state.isSpectator || !HeroModelPreference.enabled(player)) return false;
        int legend = selectedLegend(player);
        if (legend == HeroState.NONE) return false;
        try {
            HeroModel model = HeroModelAssets.forLegend(legend);
            int hand = model.boneIndex(arm == HumanoidArm.RIGHT ? "ja_r_propHand" : "ja_l_propHand");
            if (hand < 0) return false;
            Rig rig = RIGS.computeIfAbsent(model.id(), ignored -> new Rig(model));
            float partialTick = Math.clamp(state.ageInTicks - player.tickCount, 0f, 1f);
            rig.animate(model, state, partialTick);
            PoseStack socket = new PoseStack();
            orientAtPlayerFeet(socket,
                    HeroAnimationAssets.crouchRequested(state.isCrouching, player.isShiftKeyDown()));
            applyBonePose(socket, rig.global[hand]);
            output.set(socket.last().pose());
            return true;
        } catch (IOException | RuntimeException failure) {
            String key = "prop-hand:" + legend;
            if (REPORTED_ERRORS.add(key)) LOGGER.error("Unable to evaluate Apex hero prop-hand socket", failure);
            return false;
        }
    }

    /** Map an authored palm to the actual animated hand, without changing body bones. */
    static boolean heirloomSocket(AvatarRenderState state, HumanoidArm arm, ArmFrame source,
                                   Vector3f palm, Matrix4f output) {
        if (source == null || !propHandTransform(state, arm, output)) return false;
        var player = (Player) Minecraft.getInstance().level.getEntity(state.id);
        try {
            HeroModel model = HeroModelAssets.forLegend(selectedLegend(player));
            Rig rig = RIGS.get(model.id());
            String side = arm == HumanoidArm.RIGHT ? "r" : "l";
            Vector3f grip = output.getTranslation(new Vector3f());
            PoseStack basis = new PoseStack();
            orientAtPlayerFeet(basis, HeroAnimationAssets.crouchRequested(state.isCrouching, player.isShiftKeyDown()));
            Matrix4f body = basis.last().pose();
            Vector3f elbow = body.transformPosition(rig.global[model.boneIndex("def_" + side + "_elbow")]
                    .getTranslation(new Vector3f()));
            Vector3f index = body.transformPosition(rig.global[model.boneIndex("def_" + side + "_finIndexB")]
                    .getTranslation(new Vector3f()));
            Vector3f pinky = body.transformPosition(rig.global[model.boneIndex("def_" + side + "_finPinkyA")]
                    .getTranslation(new Vector3f()));
            gripBasis(output, grip, elbow, index, pinky, arm == HumanoidArm.RIGHT);
        } catch (IOException failure) {
            return false;
        }
        alignGrip(output, source, palm, state.mainArm == HumanoidArm.LEFT);
        return true;
    }

    static void gripBasis(Matrix4f output, Vector3f grip, Vector3f elbow, Vector3f index, Vector3f pinky, boolean right) {
        // ArmFrame's Y follows the forearm, rather than the curled index finger.
        Vector3f y = new Vector3f(grip).sub(elbow).normalize();
        Vector3f x = new Vector3f(index).sub(pinky);
        x.fma(-x.dot(y), y).normalize();
        if (!right) x.negate();
        Vector3f z = new Vector3f(x).cross(y).normalize();
        output.set(new Matrix3f(x, y, z)).setTranslation(grip);
    }

    static void alignGrip(Matrix4f output, ArmFrame source, Vector3f palm) {
        alignGrip(output, source, palm, false);
    }

    static void alignGrip(Matrix4f output, ArmFrame source, Vector3f palm, boolean mirrored) {
        Quaternionf hand = output.getUnnormalizedRotation(new Quaternionf()).normalize();
        Vector3f origin = output.getTranslation(new Vector3f());
        // Source frames are in blocks; remove the native skeleton's inch scale.
        output.translationRotateScale(origin, hand, new Vector3f(mirrored ? -1 : 1, 1, 1));
        output.rotate(source.rotation().invert());
        Vector3f offset = output.transformDirection(new Vector3f(palm));
        output.setTranslation(origin.sub(offset));
    }

    static boolean customBody(AvatarRenderState state) {
        Minecraft client = Minecraft.getInstance();
        return client.level != null && client.level.getEntity(state.id) instanceof Player player
                && !state.isSpectator && HeroModelPreference.enabled(player) && selectedLegend(player) != HeroState.NONE;
    }

    static int ambientLightFloor(int packedLight) {
        return packedLight;
    }

    private static int selectedLegend(Player player) {
        // Use the HUD's authoritative attachment locally; remote renderers receive the all-tracking preference sync.
        return player instanceof LocalPlayer ? Heroes.state(player).legend() : HeroModelPreference.legend(player);
    }

    static int shadeAlbedoTint(int argb) {
        return argb;
    }

    private static void applyBonePose(PoseStack poses, Matrix4f bonePose) {
        poses.last().pose().mul(bonePose);
        poses.last().normal().mul(new Matrix3f(bonePose).invert().transpose());
    }

    static void orientAtPlayerFeet(PoseStack poses, boolean crouching) {
        // The player renderer offsets its crouched model by -2/16 blocks. The Apex clip already crouches.
        float crouchOffset = crouching ? 0.125f / VANILLA_AVATAR_SCALE : 0f;
        // Undo the vanilla pixel origin and 15/16 size, retaining the actual entity's scale and body yaw.
        poses.translate(0f, 1.501f - crouchOffset, 0f);
        float scale = MODEL_SCALE / VANILLA_AVATAR_SCALE;
        poses.scale(scale, -scale, -scale);
    }

    private static float[] skin(Mesh mesh, Matrix4f[] skinMatrices, Matrix3f[] normalMatrices) {
        float[] output = new float[mesh.vertexCount() * 8];
        Vector3f position = new Vector3f();
        Vector3f normal = new Vector3f();
        Vector3f transformed = new Vector3f();
        for (int vertex = 0; vertex < mesh.vertexCount(); vertex++) {
            position.zero();
            normal.zero();
            float x = mesh.positionX(vertex), y = mesh.positionY(vertex), z = mesh.positionZ(vertex);
            float nx = mesh.normalX(vertex), ny = mesh.normalY(vertex), nz = mesh.normalZ(vertex);
            for (int influence = 0; influence < 8; influence++) {
                float weight = mesh.weight(vertex, influence);
                if (weight == 0) continue;
                int bone = mesh.boneIndex(vertex, influence);
                skinMatrices[bone].transformPosition(x, y, z, transformed);
                position.fma(weight, transformed);
                normalMatrices[bone].transform(nx, ny, nz, transformed);
                normal.fma(weight, transformed);
            }
            if (normal.lengthSquared() > 1.0e-12f) normal.normalize();
            int offset = vertex * 8;
            output[offset] = position.x;
            output[offset + 1] = position.y;
            output[offset + 2] = position.z;
            output[offset + 3] = mesh.u(vertex);
            output[offset + 4] = mesh.v(vertex);
            output[offset + 5] = normal.x;
            output[offset + 6] = normal.y;
            output[offset + 7] = normal.z;
        }
        return output;
    }

    private static void submitMesh(PoseStack poses, SubmitNodeCollector collector, Mesh mesh, float[] vertices,
                                   RenderType material, int color, int overlay, int light) {
        collector.submitCustomGeometry(poses, material, (pose, output) -> emit(mesh, vertices, pose, output,
                color, overlay, light));
    }

    private static void emit(Mesh mesh, float[] vertices, PoseStack.Pose pose, VertexConsumer output,
                             int color, int overlay, int light) {
        Vector3f normal = new Vector3f();
        Vector3f position = new Vector3f();
        boolean reflected = pose.pose().determinant3x3() < 0;
        for (int face = 0; face < mesh.indexCount(); face += 3) {
            // Entity materials consume quads. A,B,C,C gives one triangle and one degenerate triangle.
            for (int corner = 0; corner < 4; corner++) {
                int index = Math.min(corner, 2);
                int offset = mesh.index(face + (reflected ? 2 - index : index)) * 8;
                pose.transformNormal(vertices[offset + 5], vertices[offset + 6], vertices[offset + 7], normal);
                pose.pose().transformPosition(vertices[offset], vertices[offset + 1], vertices[offset + 2], position);
                output.addVertex(position.x, position.y, position.z, color,
                        vertices[offset + 3], vertices[offset + 4], overlay, light, normal.x, normal.y, normal.z);
            }
        }
    }

    static final class Rig {
        private final Matrix4f[] bindLocal;
        private final Matrix4f[] local;
        private final Matrix4f[] blendScratch;
        private final Matrix4f[] global;
        private final int[] parents;
        private final int[] order;
        private final Matrix4f[] inverseBind;
        private final Matrix4f[] skin;
        private final Matrix3f[] normal;

        Rig(HeroModel model) {
            int count = model.bones().size();
            bindLocal = new Matrix4f[count];
            local = new Matrix4f[count];
            blendScratch = new Matrix4f[count];
            global = new Matrix4f[count];
            inverseBind = new Matrix4f[count];
            skin = new Matrix4f[count];
            normal = new Matrix3f[count];
            order = new int[count];
            parents = new int[count];
            for (int i = 0; i < count; i++) {
                Bone bone = model.bones().get(i);
                parents[i] = bone.parentIndex();
                bindLocal[i] = new Matrix4f().translationRotateScale(new Vector3f(bone.x(), bone.y(), bone.z()),
                        new Quaternionf(bone.qx(), bone.qy(), bone.qz(), bone.qw()), new Vector3f(1));
                local[i] = new Matrix4f(bindLocal[i]);
                blendScratch[i] = new Matrix4f(bindLocal[i]);
                global[i] = new Matrix4f();
                skin[i] = new Matrix4f();
                normal[i] = new Matrix3f();
            }
            boolean[] ordered = new boolean[count];
            int next = 0;
            for (int i = 0; i < count; i++) next = orderBone(i, ordered, next);
            updateGlobal();
            for (int i = 0; i < count; i++) inverseBind[i] = new Matrix4f(global[i]).invert();
        }

        private int orderBone(int i, boolean[] ordered, int next) {
            if (ordered[i]) return next;
            if (parents[i] >= 0) next = orderBone(parents[i], ordered, next);
            ordered[i] = true;
            order[next] = i;
            return next + 1;
        }

        private void updateGlobal() {
            for (int i : order) {
                if (parents[i] < 0) global[i].set(local[i]);
                else global[parents[i]].mul(local[i], global[i]);
            }
        }

        private void animate(HeroModel model, AvatarRenderState state, float partial) {
            for (int i = 0; i < local.length; i++) local[i].set(bindLocal[i]);
            HeroAnimationAssets.apply(model, state, partial, local, blendScratch);
            updateGlobal();
            HeirloomThirdPerson.RigPose heirloom = HeirloomThirdPerson.rigPose(state);
            Player player = (Player)Minecraft.getInstance().level.getEntity(state.id);
            if (heirloom != null && !HeroClient.pathfinderZiplineRiding(player) && !PathfinderCableClient.grappling(player))
                retargetHeirloom(model, state, heirloom);
            for (int i = 0; i < local.length; i++) {
                global[i].mul(inverseBind[i], skin[i]);
                skin[i].normal(normal[i]);
            }
        }

        private void retargetHeirloom(HeroModel model, AvatarRenderState state, HeirloomThirdPerson.RigPose pose) {
            PoseStack basis = new PoseStack();
            orientAtPlayerFeet(basis, state.isCrouching);
            Matrix4f body = basis.last().pose();
            for (HumanoidArm side : HumanoidArm.values()) {
                boolean main = side == pose.main();
                if (!main && !pose.supportFree()) continue;
                String prefix = side == HumanoidArm.RIGHT ? "r" : "l";
                int shoulder = model.boneIndex("def_" + prefix + "_shoulder");
                int elbow = model.boneIndex("def_" + prefix + "_elbow");
                int wrist = model.boneIndex("def_" + prefix + "_wrist");
                int prop = model.boneIndex("ja_" + prefix + "_propHand");
                if (shoulder < 0 || elbow < 0 || wrist < 0 || prop < 0) continue;
                Vector3f grip = global[prop].getTranslation(new Vector3f());
                Matrix4f nativeGrip = new Matrix4f();
                gripBasis(nativeGrip, body.transformPosition(new Vector3f(grip)),
                        body.transformPosition(global[elbow].getTranslation(new Vector3f())),
                        body.transformPosition(global[model.boneIndex("def_" + prefix + "_finIndexB")].getTranslation(new Vector3f())),
                        body.transformPosition(global[model.boneIndex("def_" + prefix + "_finPinkyA")].getTranslation(new Vector3f())),
                        side == HumanoidArm.RIGHT);
                ArmFrame rest = main ? pose.rest().mainFrame() : pose.rest().supportFrame();
                ArmFrame current = main ? pose.current().mainFrame() : pose.current().supportFrame();
                Vector3f restPalm = main ? pose.rest().mainPalm() : pose.rest().supportPalm();
                Vector3f palm = main ? pose.current().mainPalm() : pose.current().supportPalm();
                boolean mirrored = pose.main() == HumanoidArm.LEFT;
                Matrix4f source = new Matrix4f(nativeGrip);
                alignGrip(source, rest, restPalm, mirrored);
                Vector3f target = new Matrix4f(body).invert().transformPosition(source.transformPosition(new Vector3f(palm)));
                // Resolve mirrored source axes explicitly before extracting a rotation.
                Matrix4f aimed = new Matrix4f(source).rotate(current.rotation()).scale(mirrored ? -1 : 1, 1, 1);
                Quaternionf delta = aimed.getUnnormalizedRotation(new Quaternionf()).normalize()
                        .mul(nativeGrip.getUnnormalizedRotation(new Quaternionf()).normalize().invert());
                Quaternionf bodyRotation = body.getUnnormalizedRotation(new Quaternionf()).normalize();
                delta = new Quaternionf(bodyRotation).invert().mul(delta).mul(bodyRotation).normalize();
                Quaternionf wristRotation = delta.mul(global[wrist].getUnnormalizedRotation(new Quaternionf()).normalize(), new Quaternionf());
                Vector3f offset = delta.transform(new Vector3f(grip).sub(global[wrist].getTranslation(new Vector3f())));
                target.sub(offset);
                aimArm(shoulder, elbow, wrist, target);
                setGlobalRotation(local[wrist], global[parents[wrist]], wristRotation);
                updateGlobal();
            }
        }

        private void aimArm(int shoulder, int elbow, int wrist, Vector3f target) {
            Vector3f a = global[shoulder].getTranslation(new Vector3f());
            Vector3f b = global[elbow].getTranslation(new Vector3f());
            Vector3f c = global[wrist].getTranslation(new Vector3f());
            Vector3f bend = solveElbow(a, b, c, target);
            Quaternionf upper = new Quaternionf().rotationTo(new Vector3f(b).sub(a).normalize(), new Vector3f(bend).sub(a).normalize())
                    .mul(global[shoulder].getUnnormalizedRotation(new Quaternionf()).normalize());
            setGlobalRotation(local[shoulder], global[parents[shoulder]], upper);
            updateGlobal();
            b = global[elbow].getTranslation(b);
            c = global[wrist].getTranslation(c);
            Quaternionf lower = new Quaternionf().rotationTo(new Vector3f(c).sub(b).normalize(), new Vector3f(target).sub(b).normalize())
                    .mul(global[elbow].getUnnormalizedRotation(new Quaternionf()).normalize());
            setGlobalRotation(local[elbow], global[parents[elbow]], lower);
            updateGlobal();
        }

    }

    static Vector3f solveElbow(Vector3f shoulder, Vector3f elbow, Vector3f wrist, Vector3f target) {
        float upper = shoulder.distance(elbow), lower = elbow.distance(wrist);
        Vector3f direction = new Vector3f(target).sub(shoulder);
        if (direction.lengthSquared() < 1e-8f) direction.set(wrist).sub(shoulder);
        direction.normalize();
        float distance = Math.clamp(shoulder.distance(target), Math.abs(upper - lower) + .001f, upper + lower - .001f);
        target.set(shoulder).fma(distance, direction);
        Vector3f plane = new Vector3f(elbow).sub(shoulder);
        plane.fma(-plane.dot(direction), direction);
        if (plane.lengthSquared() < 1e-8f) {
            plane.set(0, 0, -1);
            if (Math.abs(plane.dot(direction)) > .99f) plane.set(1, 0, 0);
            plane.fma(-plane.dot(direction), direction);
        }
        plane.normalize();
        float along = (upper * upper + distance * distance - lower * lower) / (2 * distance);
        float across = (float)Math.sqrt(Math.max(0, upper * upper - along * along));
        return new Vector3f(shoulder).fma(along, direction).fma(across, plane);
    }

    /** Set one local bone so its evaluated world rotation matches the requested skeleton-space rotation. */
    static void setGlobalRotation(Matrix4f localPose, Matrix4f parentPose, Quaternionf worldRotation) {
        Vector3f position = localPose.getTranslation(new Vector3f());
        Vector3f scale = localPose.getScale(new Vector3f());
        Quaternionf parentRotation = parentPose.getUnnormalizedRotation(new Quaternionf()).normalize();
        Quaternionf localRotation = parentRotation.invert().mul(worldRotation, new Quaternionf()).normalize();
        localPose.translationRotateScale(position, localRotation, scale);
    }

    /** Undo the avatar root's Y/Z reflection; uniform model scale cancels in aim normalization. */
    static Vector3f rigDirection(Vector3f transformedDirection) {
        return new Vector3f(transformedDirection.x, -transformedDirection.y, -transformedDirection.z);
    }
}
