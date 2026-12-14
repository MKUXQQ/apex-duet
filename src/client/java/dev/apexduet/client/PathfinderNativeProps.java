package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.client.HeroModelAssets.HeroModel;
import dev.apexduet.hero.HeroModelPreference;
import dev.apexduet.hero.HeroState;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original game meshes and deployment curves exported from common.rpak. */
public final class PathfinderNativeProps {
    private static final float SCALE = HeroAvatarRenderer.MODEL_SCALE;
    private static final float STAND_SCALE = 2.70f / 112.47348f;
    private static final Map<String, Matrix4f[]> POSES = new HashMap<>();
    private static float hookTip = Float.NaN;

    private static HeroModel model(String id) {
        try { return HeroModelAssets.load(id); }
        catch (IOException error) { throw new UncheckedIOException(error); }
    }

    private static Matrix4f[] pose(HeroModel model, String action, float age) {
        Matrix4f[] result = POSES.computeIfAbsent(model.id(), ignored -> {
            Matrix4f[] matrices = new Matrix4f[model.bones().size()];
            for (int i = 0; i < matrices.length; i++) matrices[i] = new Matrix4f();
            return matrices;
        });
        HeroAnimationAssets.sampleNative(model, action, age, result);
        return result;
    }

    static void stand(PoseStack poses, SubmitNodeCollector out, Vec3 camera, Vec3 cable, Vec3 toward,
                       float age, int light) {
        HeroModel model = model("pathfinder_zipline_stand");
        Matrix4f[] local = pose(model, age < 20f / 30f ? "expand" : "idle", age);
        Vec3 base = cable.add(0, -2.70, 0).subtract(camera);
        poses.pushPose();
        poses.translate((float)base.x, (float)base.y, (float)base.z);
        poses.rotate(new Quaternionf().rotationY((float)Math.atan2(toward.x, toward.z)));
        poses.scale(STAND_SCALE, STAND_SCALE, -STAND_SCALE);
        // The source trigger is 2.7383 units forward of the pole axis.
        poses.translate(0, 0, -2.738266f);
        HeroAvatarRenderer.submitNative(model, local, poses, out, light);
        poses.popPose();
    }

    static void hook(PoseStack poses, SubmitNodeCollector out, Vec3 camera, Vec3 point, Vec3 direction, int light) {
        Vec3 offset = point.subtract(camera);
        poses.pushPose();
        poses.translate((float)offset.x, (float)offset.y, (float)offset.z);
        if (direction.lengthSqr() > 1e-8)
            poses.rotate(new Quaternionf().rotationTo(new Vector3f(0, 0, 1), direction.toVector3f().normalize()));
        poses.scale(SCALE, SCALE, SCALE);
        HeroModel hook = model("pathfinder_grapple_hook");
        if (Float.isNaN(hookTip)) {
            hookTip = Float.NEGATIVE_INFINITY;
            for (var mesh : hook.meshes()) for (int i = 0; i < mesh.vertexCount(); i++)
                hookTip = Math.max(hookTip, mesh.positionZ(i));
        }
        poses.translate(0, 0, -hookTip);
        HeroAvatarRenderer.submitNative(hook, null, poses, out, light);
        poses.popPose();
    }

    static boolean equipped(AvatarRenderState state, PoseStack poses, SubmitNodeCollector out, int light) {
        var client = Minecraft.getInstance();
        if (client.level == null || !(client.level.getEntity(state.id) instanceof Player player)
                || !HeroModelPreference.enabled(player)) return false;
        var event = HeroModelPreference.actionEvent(player);
        float age = (client.level.getGameTime() - event.gameTime() + state.ageInTicks - player.tickCount) * .05f;
        if (event.legend() != HeroState.PATHFINDER || event.action() != HeroModelPreference.ACTION_ULTIMATE
                || age < 0 || age >= 1.7f) return false;
        Matrix4f socket = new Matrix4f();
        if (!HeroAvatarRenderer.propHandTransform(state, state.mainArm, socket)) return false;
        poses.pushPose();
        poses.mulPose(socket);
        HeroAvatarRenderer.submitNative(model("pathfinder_zipline_gun"), null, poses, out, light);
        poses.popPose();
        return true;
    }

    static boolean deploying(AvatarRenderState state) {
        var client = Minecraft.getInstance();
        if (client.level == null || !(client.level.getEntity(state.id) instanceof Player player)) return false;
        var event = HeroModelPreference.actionEvent(player);
        float age = (client.level.getGameTime() - event.gameTime() + state.ageInTicks - player.tickCount) * .05f;
        return event.legend() == HeroState.PATHFINDER && event.action() == HeroModelPreference.ACTION_ULTIMATE
                && age >= 0 && age < 1.7f;
    }

    static Matrix4f boneTransform(HeroModel model, Matrix4f[] local, String bone) {
        int index = model.boneIndex(bone);
        Matrix4f result = new Matrix4f(local[index]);
        for (int parent = model.bones().get(index).parentIndex(); parent >= 0;
             parent = model.bones().get(parent).parentIndex()) local[parent].mul(result, result);
        return result;
    }

    static Matrix4f viewTransform(HeroModel model, Matrix4f[] local) {
        // Apex camera +Z faces forward. Minecraft view space faces -Z.
        return new Matrix4f().scaling(-SCALE, SCALE, -SCALE)
                .mul(boneTransform(model, local, "jx_c_camera").invert());
    }

    static KunaiMotion.Hand hand(HeroModel model, Matrix4f[] local, Matrix4f view, boolean right) {
        String prefix = right ? "def_r_" : "def_l_";
        Vector3f[] points = new Vector3f[5];
        String[] names = {"finIndexB", "finIndexC", "wrist", "elbow", "finPinkyA"};
        for (int i = 0; i < points.length; i++)
            points[i] = view.transformPosition(boneTransform(model, local, prefix + names[i])
                    .getTranslation(new Vector3f()));
        return new KunaiMotion.Hand(points[0], points[1], points[2], points[3], points[4]);
    }

    public static boolean replacesOffhand(float partial) {
        return PathfinderCableClient.grappleAge(Minecraft.getInstance().player, partial) >= 0;
    }

    static Vector3f grappleWrist(Player player, float partial) {
        float age = PathfinderCableClient.grappleAge(player, partial);
        if (age < 0) return null;
        HeroModel model = model("pathfinder_zipline_view");
        Matrix4f[] local = pose(model, age < .3f ? "grapple_fire" : "grapple_idle", age < .3f ? age : age - .3f);
        HeroModel launcher = model("pathfinder_grapple_launcher");
        Matrix4f[] launcherPose = pose(launcher, age < .3f ? "grapple_fire" : "grapple_idle", age < .3f ? age : age - .3f);
        return launcherTransform(model, local, launcher, launcherPose)
                .transformPosition(boneTransform(launcher, launcherPose, "def_l_grapple_teeth_base").getTranslation(new Vector3f()));
    }

    static Matrix4f launcherTransform(HeroModel view, Matrix4f[] viewPose, HeroModel launcher, Matrix4f[] launcherPose) {
        return viewTransform(view, viewPose).mul(boneTransform(view, viewPose, "def_l_elbow"))
                .mul(boneTransform(launcher, launcherPose, "def_l_elbow").invert());
    }

    private static void grappleHands(PlayerRenderState state, PoseStack poses, SubmitNodeCollector out, float partial) {
        var player = Minecraft.getInstance().player;
        float age = PathfinderCableClient.grappleAge(player, partial);
        if (age < 0 || state.avatarRenderState.isInvisible) return;
        HeroModel model = model("pathfinder_zipline_view");
        Matrix4f[] local = pose(model, age < .3f ? "grapple_fire" : "grapple_idle", age < .3f ? age : age - .3f);
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        boolean slim = state.avatarRenderState.skin.model() == net.minecraft.world.entity.player.PlayerModelType.SLIM;
        KunaiMotion.Hand hand = hand(model, local, viewTransform(model, local), false);
        ArmFrame arm = KunaiHands.armFrame(hand, false, mirror, slim);
        if (arm != null) FirstPerson.arm(state, poses, out, state.avatarRenderState.lightCoords, arm,
                mirror, .48f, Math.clamp(hand.joint().distance(hand.wrist()) * 3.95f, .42f, .64f));
        HeroModel launcher = model("pathfinder_grapple_launcher");
        Matrix4f[] launcherPose = pose(launcher, age < .3f ? "grapple_fire" : "grapple_idle", age < .3f ? age : age - .3f);
        poses.pushPose();
        if (mirror) poses.scale(-1, 1, 1);
        poses.mulPose(launcherTransform(model, local, launcher, launcherPose));
        HeroAvatarRenderer.submitNative(launcher, launcherPose, poses, out, state.avatarRenderState.lightCoords);
        poses.popPose();
    }

    public static boolean firstPerson(PlayerRenderState state, PoseStack poses, SubmitNodeCollector out, float partial) {
        var player = Minecraft.getInstance().player;
        if (player == null || state.avatarRenderState == null) return false;
        if (replacesOffhand(partial)) { grappleHands(state, poses, out, partial); return false; }
        var event = HeroModelPreference.actionEvent(player);
        float age = (player.level().getGameTime() - event.gameTime() + partial) * .05f;
        if (event.legend() != HeroState.PATHFINDER || event.action() != HeroModelPreference.ACTION_ULTIMATE
                || age < 0 || age >= 16f / 30f) return false;
        HeroModel model = model("pathfinder_zipline_view");
        Matrix4f[] local = pose(model, "deploy", age);
        Matrix4f view = viewTransform(model, local);
        boolean mirror = state.avatarRenderState.mainArm == HumanoidArm.LEFT;
        if (!state.avatarRenderState.isInvisible) {
            boolean slim = state.avatarRenderState.skin.model() == net.minecraft.world.entity.player.PlayerModelType.SLIM;
            for (boolean right : new boolean[]{true, false}) {
                KunaiMotion.Hand hand = hand(model, local, view, right);
                ArmFrame arm = KunaiHands.armFrame(hand, right, mirror, slim);
                if (arm != null) FirstPerson.arm(state, poses, out, state.avatarRenderState.lightCoords, arm,
                        right != mirror, .48f, Math.clamp(hand.joint().distance(hand.wrist()) * 3.95f, .42f, .64f));
            }
        }
        poses.pushPose();
        if (mirror) poses.scale(-1, 1, 1);
        poses.mulPose(view);
        HeroAvatarRenderer.submitNative(model, local, poses, out, state.avatarRenderState.lightCoords);
        poses.popPose();
        return true;
    }

    private PathfinderNativeProps() {}
}
