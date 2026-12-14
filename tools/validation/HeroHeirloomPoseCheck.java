package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog.Weapon;
import dev.apexduet.hero.HeroState;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Offline coverage check for every built-in heirloom's custom-rig arm frames. */
public final class HeroHeirloomPoseCheck {
    private static final Weapon[] GENERIC = {
            Weapon.DUET, Weapon.FOX_BLADES, Weapon.GRAND_SLAM, Weapon.BUTTERFLY_KNIFE,
            Weapon.DORSAL_DAGGER, Weapon.RAPTOR_CLAW, Weapon.SERPENT_STING, Weapon.PRISM_KUNAI, Weapon.GREATSWORD, Weapon.RAIKIRI, Weapon.SHADOW_HOOK
    };

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void frame(ArmFrame frame, String label) {
        check(frame != null, "missing arm frame: " + label);
        Vector3f x = new Vector3f(frame.xx(), frame.xy(), frame.xz());
        Vector3f y = new Vector3f(frame.yx(), frame.yy(), frame.yz());
        Vector3f z = new Vector3f(frame.zx(), frame.zy(), frame.zz());
        check(x.isFinite() && y.isFinite() && z.isFinite(), "nonfinite arm frame: " + label);
        check(Math.abs(x.lengthSquared() - 1) < 1e-3f && Math.abs(y.lengthSquared() - 1) < 1e-3f
                        && Math.abs(z.lengthSquared() - 1) < 1e-3f && Math.abs(x.dot(y)) < 1e-3f
                        && new Vector3f(x).cross(y).dot(z) > .99f,
                "invalid arm basis: " + label);
    }

    private static HeirloomPoseClient.Track carry(Weapon weapon) {
        String clip = switch (weapon) {
            case DUET -> "REST";
            case FOX_BLADES, DORSAL_DAGGER, SERPENT_STING, PRISM_KUNAI, GREATSWORD, RAIKIRI, SHADOW_HOOK -> "IDLE";
            case GRAND_SLAM -> "3";
            case BUTTERFLY_KNIFE -> "0";
            case RAPTOR_CLAW -> "idle_01";
            case WRAITH_KUNAI -> throw new IllegalArgumentException("Kunai uses its dedicated renderer");
        };
        return new HeirloomPoseClient.Track(weapon, clip, 0, 1, 0);
    }

    private static void genericWeapons() {
        for (Weapon weapon : Weapon.values()) {
            check(HeirloomThirdPerson.customArmPoseSupported(weapon) == (weapon != Weapon.WRAITH_KUNAI),
                    "weapon route classification changed: " + weapon);
        }
        for (Weapon weapon : GENERIC) {
            check(HeirloomThirdPerson.customArmPoseSupported(weapon), "weapon omitted from generic pose route: " + weapon);
            HeirloomThirdPerson.Frame pose = HeirloomThirdPerson.frame(carry(weapon), null, 0, false);
            frame(pose.mainFrame(), weapon + "/main");
            frame(pose.supportFrame(), weapon + "/support");
            for (boolean slim : new boolean[]{false, true}) {
                for (HumanoidArm mainArm : HumanoidArm.values()) {
                    for (HumanoidArm arm : HumanoidArm.values()) {
                        ArmFrame source = arm == mainArm ? pose.mainFrame() : pose.supportFrame();
                        Vector3f direction = new Vector3f(arm == HumanoidArm.RIGHT ? -.31f : .31f, .71f, -.46f).normalize();
                        Quaternionf rotation = HeirloomThirdPerson.resolveArmRotation(
                                arm, direction, source, slim, mainArm);
                        check(rotation != null && rotation.isFinite(), "generic arm aim failed: " + weapon + "/" + mainArm + "/" + arm);
                        Vector3f palm = new Vector3f((arm == HumanoidArm.RIGHT ? -1 : 1)
                                * (slim ? 1.75f : 2.75f) / 16f, 10f / 16f, -1.55f / 16f).normalize();
                        check(rotation.transform(palm).distance(direction) < 1e-3f,
                                "generic hand points away from its target: " + weapon + "/" + mainArm + "/" + arm);
                    }
                }
            }
        }
        check(!HeirloomThirdPerson.customArmPoseSupported(Weapon.WRAITH_KUNAI),
                "Wraith Kunai must stay on its independent pose route");
        for (int action = 0; action <= 5; action++) {
            for (float time : new float[]{0, .25f, .75f, 1.25f}) {
                var pose = HeirloomThirdPerson.frame(new HeirloomPoseClient.Track(
                        Weapon.BUTTERFLY_KNIFE, Integer.toString(action), 0, 1, time), null, 0, false);
                frame(pose.mainFrame(), "butterfly/" + action + "/main");
                frame(pose.supportFrame(), "butterfly/" + action + "/support");
            }
        }
    }

    private static void kunai() {
        check(KunaiThirdPerson.customArmPoseSupported(), "Kunai custom-rig route is disabled");
        for (var action : dev.apexduet.hero.HeroActionCatalog.Action.values()) {
            int variants = dev.apexduet.hero.HeroActionCatalog.variants(Weapon.WRAITH_KUNAI, action);
            for (int variant = 0; variant < variants; variant++) {
                var clip = KunaiMotion.clip(KunaiHands.demoTrack(action, variant));
                for (float time : new float[]{0, clip.duration() * .37f, Math.max(0, clip.duration() - .001f)}) {
                    KunaiMotion.Sample sample = clip.sample(time);
                    for (boolean slim : new boolean[]{false, true}) {
                        for (HumanoidArm mainArm : HumanoidArm.values()) {
                            for (HumanoidArm arm : HumanoidArm.values()) {
                                boolean main = arm == mainArm;
                                KunaiMotion.Hand hand = main ? sample.right() : sample.left();
                                ArmFrame source = KunaiHands.armFrame(hand, main,
                                        mainArm == HumanoidArm.LEFT, slim);
                                frame(source, "kunai/" + action + "/" + variant + "/" + mainArm + "/" + arm);
                                Vector3f direction = new Vector3f(arm == HumanoidArm.RIGHT ? -.29f : .29f, .73f, -.44f).normalize();
                                Quaternionf rotation = KunaiThirdPerson.resolveCustomArmRotation(
                                        arm, mainArm, slim, sample, direction);
                                check(rotation != null && rotation.isFinite(),
                                        "Kunai custom-rig arm aim failed: " + action + "/" + variant + "/" + mainArm + "/" + arm);
                                Matrix4f basis = new Matrix4f().translation(0, .02f, .12f)
                                        .scale(mainArm == HumanoidArm.RIGHT ? -1 : 1, -1, 1);
                                Vector3f authored = KunaiThirdPerson.authoredXAxis(hand, main,
                                        mainArm == HumanoidArm.LEFT, slim, basis);
                                Vector3f actual = rotation.transform(new Vector3f(1, 0, 0));
                                authored.fma(-authored.dot(direction), direction).normalize();
                                actual.fma(-actual.dot(direction), direction).normalize();
                                check(actual.dot(authored) > .999f,
                                        "Kunai mirrored palm axis changed side: " + action + "/" + variant + "/" + mainArm + "/" + arm);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void modelChains() throws Exception {
        for (int legend : new int[]{HeroState.PATHFINDER, HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE}) {
            var model = HeroModelAssets.forLegend(legend);
            for (HumanoidArm arm : HumanoidArm.values()) {
                String side = arm == HumanoidArm.RIGHT ? "r" : "l";
                check(model.boneIndex("def_" + side + "_shoulder") >= 0
                                && model.boneIndex("def_" + side + "_wrist") >= 0
                                && model.boneIndex("ja_" + side + "_propHand") >= 0,
                        "custom hero is missing its heirloom arm chain: " + model.id() + "/" + side);
            }
        }
    }

    private static void nativeGrips() throws Exception {
        var load = HeroAnimationAssets.class.getDeclaredMethod("loadIfPresent", HeroModelAssets.HeroModel.class, String.class);
        load.setAccessible(true);
        Object example = load.invoke(null, HeroModelAssets.load("pathfinder"), "idle");
        var carry = HeroAnimationAssets.class.getDeclaredMethod("applyCarryPose", HeroModelAssets.HeroModel.class,
                example.getClass(), float.class, Matrix4f[].class, Matrix4f[].class);
        carry.setAccessible(true);
        int checked = 0;
        for (int legend : new int[]{HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE, HeroState.PATHFINDER}) {
            var model = HeroModelAssets.forLegend(legend);
            for (Weapon weapon : Weapon.values()) {
                var rest = weapon == Weapon.WRAITH_KUNAI ? KunaiThirdPerson.rigFrame(KunaiMotion.clip("idle").sample(0))
                        : HeirloomThirdPerson.restFrame(weapon);
                String kind = weapon.dual() ? "dual" : weapon == Weapon.GRAND_SLAM || weapon == Weapon.GREATSWORD
                        || weapon == Weapon.RAIKIRI ? "bat" : "knife";
                for (String action : new String[]{"idle", "walk", "run", "sprint", "crouch"}) {
                    for (float time : new float[]{0, .2f, .5f}) {
                        Matrix4f[] local = new Matrix4f[model.bones().size()];
                        Matrix4f[] scratch = new Matrix4f[local.length];
                        java.util.Arrays.setAll(local, ignored -> new Matrix4f());
                        java.util.Arrays.setAll(scratch, ignored -> new Matrix4f());
                        HeroAnimationAssets.sampleNative(model, action, time, local);
                        Matrix4f[] before = new Matrix4f[local.length];
                        java.util.Arrays.setAll(before, i -> new Matrix4f(local[i]));
                        carry.invoke(null, model, load.invoke(null, model, "carry_" + kind + "_" + action), time, local, scratch);
                        for (int i = 0; i < local.length; i++) {
                            check(local[i].getTranslation(new Vector3f()).distance(before[i].getTranslation(new Vector3f())) < 1e-5f,
                                    "Native carry changed limb length: " + model.id() + "/" + weapon + "/" + i);
                        }
                        for (HumanoidArm side : HumanoidArm.values()) {
                            String prefix = side == HumanoidArm.RIGHT ? "r" : "l";
                            var root = new com.mojang.blaze3d.vertex.PoseStack();
                            HeroAvatarRenderer.orientAtPlayerFeet(root, action.equals("crouch"));
                            var body = root.last().pose();
                            var grip = body.transformPosition(PathfinderNativeProps.boneTransform(model, local, "ja_" + prefix + "_propHand")
                                    .getTranslation(new Vector3f()));
                            var elbow = body.transformPosition(PathfinderNativeProps.boneTransform(model, local, "def_" + prefix + "_elbow")
                                    .getTranslation(new Vector3f()));
                            var index = body.transformPosition(PathfinderNativeProps.boneTransform(model, local, "def_" + prefix + "_finIndexB")
                                    .getTranslation(new Vector3f()));
                            var pinky = body.transformPosition(PathfinderNativeProps.boneTransform(model, local, "def_" + prefix + "_finPinkyA")
                                    .getTranslation(new Vector3f()));
                            var socket = new Matrix4f();
                            HeroAvatarRenderer.gripBasis(socket, grip, elbow, index, pinky, side == HumanoidArm.RIGHT);
                            check(socket.transformDirection(new Vector3f(0,1,0)).dot(new Vector3f(grip).sub(elbow).normalize()) > .999f,
                                    "Grip basis must use forearm direction instead of curled fingers: " + model.id() + "/" + side);
                            var rotation = socket.getUnnormalizedRotation(new Quaternionf());
                            for (boolean main : new boolean[]{true, false}) {
                                var basis = new Matrix4f(socket);
                                var source = main ? rest.mainFrame() : rest.supportFrame();
                                var palm = main ? rest.mainPalm() : rest.supportPalm();
                                HeroAvatarRenderer.alignGrip(basis, source, palm);
                                check(basis.isFinite() && basis.transformPosition(new Vector3f(palm)).distance(grip) < 1e-5f,
                                        "Weapon left native hand: " + model.id() + "/" + weapon + "/" + action + "/" + side);
                                check(Math.abs(basis.getUnnormalizedRotation(new Quaternionf()).mul(source.rotation()).dot(rotation)) > .999f,
                                        "Weapon grip flipped away from fingers: " + model.id() + "/" + weapon);
                                checked++;
                            }
                        }
                        for (int i = 0; i < local.length; i++) {
                            String bone = model.bones().get(i).name();
                            if (bone.contains("thigh") || bone.contains("knee") || bone.contains("ankle"))
                                check(local[i].equals(before[i]), "Weapon carry changed the base leg animation: " + bone);
                        }
                    }
                }
            }
        }
        System.out.println("PASS: " + checked + " native hero/weapon/gait/hand samples retain limb lengths, feet and palm alignment.");
    }

    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        genericWeapons();
        kunai();
        modelChains();
        nativeGrips();
        elbowReach();
        butterflyRest();
        animatedArms();
        System.out.println("PASS: " + GENERIC.length + " generic pose tracks and the dedicated Kunai route resolve both hands for four custom hero rigs and both arm sides.");
    }

    private static void butterflyRest() throws Exception {
        var rest = HeirloomThirdPerson.restFrame(Weapon.BUTTERFLY_KNIFE);
        var held = HeirloomThirdPerson.frame(new HeirloomPoseClient.Track(Weapon.BUTTERFLY_KNIFE,"0",0,0,100),null,0,false);
        check(rest.mainPalm().distance(held.mainPalm()) < 1e-6f && rest.supportPalm().distance(held.supportPalm()) < 1e-6f,
                "Butterfly rest must match the final held idle frame, not the raised entry pose");
        var localField = HeroAvatarRenderer.Rig.class.getDeclaredField("local");localField.setAccessible(true);
        var globalField = HeroAvatarRenderer.Rig.class.getDeclaredField("global");globalField.setAccessible(true);
        var update = HeroAvatarRenderer.Rig.class.getDeclaredMethod("updateGlobal");update.setAccessible(true);
        var retarget = HeroAvatarRenderer.Rig.class.getDeclaredMethod("retargetHeirloom", HeroModelAssets.HeroModel.class,
                net.minecraft.client.renderer.entity.state.AvatarRenderState.class, HeirloomThirdPerson.RigPose.class);
        retarget.setAccessible(true);
        for (int legend : new int[]{HeroState.MAGGIE,HeroState.VANTAGE,HeroState.OCTANE,HeroState.PATHFINDER}) {
            var model = HeroModelAssets.forLegend(legend);
            for (HumanoidArm main : HumanoidArm.values()) {
                var rig = new HeroAvatarRenderer.Rig(model);
                Matrix4f[] local = (Matrix4f[])localField.get(rig);
                HeroAnimationAssets.sampleNative(model,"carry_knife_idle",0,local);update.invoke(rig);
                Matrix4f[] global = (Matrix4f[])globalField.get(rig);
                Matrix4f[] before = new Matrix4f[global.length];
                java.util.Arrays.setAll(before, i -> new Matrix4f(global[i]));
                var state = new net.minecraft.client.renderer.entity.state.AvatarRenderState();state.mainArm=main;
                retarget.invoke(rig,model,state,new HeirloomThirdPerson.RigPose(held,rest,main,true));
                for (int i=0;i<global.length;i++) {
                    String bone = model.bones().get(i).name();
                    if (bone.startsWith("def_l_") || bone.startsWith("def_r_") || bone.contains("propHand"))
                        check(global[i].equals(before[i],.003f),
                                "Static butterfly hold moved the native arm: " + model.id()+"/"+main+"/"+bone);
                }
            }
        }
        System.out.println("PASS: butterfly final idle keeps both native arm chains in place for four heroes and both main hands.");
    }

    private static void elbowReach() {
        Vector3f shoulder = new Vector3f(0, 0, 0), elbow = new Vector3f(.4f,-.5f,.3f), wrist = new Vector3f(.3f,-1.1f,0);
        for (Vector3f target : new Vector3f[]{new Vector3f(.8f,-.4f,.2f), new Vector3f(4,2,0), new Vector3f(0,0,0)}) {
            Vector3f bend = HeroAvatarRenderer.solveElbow(shoulder, elbow, wrist, target);
            check(bend.isFinite() && target.isFinite()
                    && Math.abs(shoulder.distance(bend) - shoulder.distance(elbow)) < 1e-4f
                    && Math.abs(bend.distance(target) - elbow.distance(wrist)) < 1e-4f,
                    "Animated hand reach must retain both limb lengths, including unreachable targets");
        }
    }

    private static void animatedArms() throws Exception {
        var fields = new java.util.HashMap<String, java.lang.reflect.Field>();
        for (String name : new String[]{"local", "global"}) {
            var field = HeroAvatarRenderer.Rig.class.getDeclaredField(name);
            field.setAccessible(true); fields.put(name, field);
        }
        var update = HeroAvatarRenderer.Rig.class.getDeclaredMethod("updateGlobal"); update.setAccessible(true);
        var retarget = HeroAvatarRenderer.Rig.class.getDeclaredMethod("retargetHeirloom", HeroModelAssets.HeroModel.class,
                net.minecraft.client.renderer.entity.state.AvatarRenderState.class, HeirloomThirdPerson.RigPose.class);
        retarget.setAccessible(true);
        int moved = 0;
        for (int legend : new int[]{HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE, HeroState.PATHFINDER}) {
            var model = HeroModelAssets.forLegend(legend);
            for (Weapon weapon : Weapon.values()) {
                var rest = weapon == Weapon.WRAITH_KUNAI ? KunaiThirdPerson.rigFrame(KunaiMotion.clip("idle").sample(0))
                        : HeirloomThirdPerson.restFrame(weapon);
                String draw = switch (weapon) {
                    case DUET, FOX_BLADES, DORSAL_DAGGER, SERPENT_STING, PRISM_KUNAI, GREATSWORD, RAIKIRI, SHADOW_HOOK -> "DRAW";
                    case GRAND_SLAM -> "0";
                    case BUTTERFLY_KNIFE -> "1";
                    case RAPTOR_CLAW -> "drawfirst";
                    default -> "drawfirst";
                };
                for (HumanoidArm main : HumanoidArm.values()) for (float time : new float[]{0,.15f,.3f,.5f}) {
                    var current = weapon == Weapon.WRAITH_KUNAI ? KunaiThirdPerson.rigFrame(KunaiMotion.clip(draw).sample(time))
                            : HeirloomThirdPerson.frame(new HeirloomPoseClient.Track(weapon,draw,0,1,time),null,0,false);
                    var rig = new HeroAvatarRenderer.Rig(model);
                    Matrix4f[] local = (Matrix4f[])fields.get("local").get(rig);
                    HeroAnimationAssets.sampleNative(model, "idle", 0, local);
                    update.invoke(rig);
                    Matrix4f[] before = new Matrix4f[local.length];
                    java.util.Arrays.setAll(before, i -> new Matrix4f(local[i]));
                    var state = new net.minecraft.client.renderer.entity.state.AvatarRenderState();
                    state.mainArm = main;
                    retarget.invoke(rig, model, state, new HeirloomThirdPerson.RigPose(current,rest,main,true));
                    Matrix4f[] global = (Matrix4f[])fields.get("global").get(rig);
                    boolean changed = false;
                    for (int i=0;i<local.length;i++) {
                        check(local[i].isFinite() && global[i].isFinite(), "Nonfinite animated heirloom pose: " + model.id() + "/" + weapon + "/" + draw);
                        check(local[i].getTranslation(new Vector3f()).distance(before[i].getTranslation(new Vector3f())) < 1e-5f,
                                "Draw retarget changed native limb length: " + model.id() + "/" + weapon);
                        String bone = model.bones().get(i).name();
                        if (bone.contains("thigh") || bone.contains("knee") || bone.contains("ankle") || bone.startsWith("def_c_"))
                            check(local[i].equals(before[i]), "Heirloom draw changed body or legs: " + bone);
                        changed |= !local[i].equals(before[i]);
                    }
                    if (changed) moved++;
                }
            }
        }
        check(moved > 200, "Draw animation was cancelled at a static hand socket");
        System.out.println("PASS: " + moved + " actual hero-rig draw poses animate both arms with fixed limb lengths and unchanged body/legs.");
    }

    private HeroHeirloomPoseCheck() {}
}
