package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.JsonOps;
import dev.apexduet.hero.HeirloomCombat;
import dev.apexduet.hero.HeirloomPoseNetwork;
import dev.apexduet.hero.HeroActionCatalog;
import dev.apexduet.hero.HeroActionCatalog.Action;
import dev.apexduet.hero.HeroActionCatalog.Weapon;
import dev.apexduet.hero.HeroState;
import dev.apexduet.hero.KunaiNetwork;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Offline checks of the command directory, native clocks, and the actual hand-to-model conversion. */
public final class HeroActionCheck {
    private static int variants,frames;
    private static final Method AIM;
    static {
        try {
            AIM=KunaiThirdPerson.class.getDeclaredMethod("aim",ModelPart.class,HumanoidArm.class,
                    Vector3f.class,KunaiMotion.Hand.class,Matrix4f.class,boolean.class,boolean.class,boolean.class);
            AIM.setAccessible(true);
        } catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);}
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static float duration(Weapon weapon,Action action,int variant){
        return switch(weapon){
            case DUET->DuetClient.demoDuration(action,variant);
            case FOX_BLADES->FoxBladeHands.demoDuration(action,variant);
            case GRAND_SLAM->GrandSlamHands.demoDuration(action,variant);
            case BUTTERFLY_KNIFE->OctanePov.demoDuration(action,variant);
            case DORSAL_DAGGER->DorsalDaggerHands.demoDuration(action,variant);
            case RAPTOR_CLAW->RaptorClawHands.demoDuration(action,variant);
            case SERPENT_STING->SerpentStingHands.demoDuration(action,variant);
            case WRAITH_KUNAI->KunaiHands.demoDuration(action,variant);
            case PRISM_KUNAI->PrismMotion.action(action,variant).duration();
            case GREATSWORD->GreatswordMotion.action(action,variant).duration();
            case RAIKIRI->RaikiriMotion.action(action,variant).duration();
            case SHADOW_HOOK->ShadowHookMotion.action(action,variant).duration();
        };
    }
    private static void hand(KunaiMotion.Hand hand,boolean main,boolean mirror,boolean slim)throws Exception{
        ArmFrame skin=KunaiHands.armFrame(hand,main,mirror,slim);
        check(skin!=null,"degenerate Kunai hand");
        var x=new Vector3f(skin.xx(),skin.xy(),skin.xz());
        var y=new Vector3f(skin.yx(),skin.yy(),skin.yz());
        var z=new Vector3f(skin.zx(),skin.zy(),skin.zz());
        check(x.isFinite()&&y.isFinite()&&z.isFinite(),"nonfinite skin basis");
        check(Math.abs(x.lengthSquared()-1)<1e-4&&Math.abs(y.lengthSquared()-1)<1e-4
                &&Math.abs(z.lengthSquared()-1)<1e-4&&Math.abs(x.dot(y))<1e-4
                &&new Vector3f(x).cross(y).dot(z)>.9999,"skin basis changed handedness");
        var basis=new Matrix4f().translation(0,.02f,.12f).scale(mirror?1:-1,-1,1);
        var authored=KunaiThirdPerson.authoredXAxis(hand,main,mirror,slim,basis);
        var expected=basis.transformDirection(new Vector3f(mirror?-x.x:x.x,x.y,x.z));
        check(authored!=null&&authored.distance(expected)<1e-5,"first/third person skin axes differ");
        HumanoidArm side=main!=mirror?HumanoidArm.RIGHT:HumanoidArm.LEFT;
        var arm=new ModelPart(List.of(),Map.of());
        arm.x=side==HumanoidArm.RIGHT?-5:5;arm.y=2;
        var target=basis.transformPosition(hand.joint(),new Vector3f());
        var direction=new Vector3f(target).sub(arm.x/16f,arm.y/16f,0).normalize();
        AIM.invoke(null,arm,side,target,hand,basis,slim,main,mirror);
        var result=new Quaternionf().rotationZYX(arm.zRot,arm.yRot,arm.xRot).transform(new Vector3f(1,0,0));
        result.fma(-result.dot(direction),direction);
        authored.fma(-authored.dot(direction),direction);
        if(result.lengthSquared()>1e-6&&authored.lengthSquared()>1e-6)
            check(result.normalize().dot(authored.normalize())>.9998,"third person palm turned backwards");
        frames++;
    }
    public static void main(String[] args)throws Exception{
        // Registry bootstrap only; no Minecraft client, world, window or server is started.
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        pathfinderUpgrades();
        dev.apexduet.hero.HeroModelSelectionCheck.run();
        heroBodies();
        heroHandFrames();
        greatswordSync();
        check(HeroActionCatalog.validVariant(Weapon.PRISM_KUNAI,Action.HEAVY,0),"missing prism heavy action");
        meleeSync(Weapon.PRISM_KUNAI);
        meleeSync(Weapon.RAIKIRI);
        meleeSync(Weapon.SHADOW_HOOK);
        for(Weapon weapon:Weapon.values()){
            int count=0;float longest=0;
            for(Action action:Action.values()){
                int n=HeroActionCatalog.variants(weapon,action);
                check(!HeroActionCatalog.validVariant(weapon,action,-1)
                        &&!HeroActionCatalog.validVariant(weapon,action,n),"unbounded variant");
                for(int v=0;v<n;v++){
                    float seconds=duration(weapon,action,v);
                    check(Float.isFinite(seconds)&&seconds>0&&seconds<60,weapon.id()+"/"+action.id()+"/"+v);
                    if(weapon==Weapon.WRAITH_KUNAI){
                        String name=KunaiHands.demoTrack(action,v);
                        check(KunaiNetwork.validClip(name),"Kunai network omitted "+name);
                        check(Math.abs(seconds-KunaiNetwork.clipDuration(name))<1e-5,"server/client clocks differ: "+name);
                        var clip=KunaiMotion.clip(name);
                        for(int i=0;i<=16;i++){
                            var sample=clip.sample(seconds*i/16f);
                            check(sample.knife().position().isFinite()&&sample.weapon().position().isFinite()
                                    &&sample.knife().rotation().isFinite()&&sample.weapon().rotation().isFinite(),"invalid native sample");
                            for(boolean mirror:new boolean[]{false,true})for(boolean slim:new boolean[]{false,true}){
                                hand(sample.right(),true,mirror,slim);hand(sample.left(),false,mirror,slim);
                            }
                        }
                    }
                    longest=Math.max(longest,seconds);count++;variants++;
                }
            }
            System.out.printf("%s: %d variants, longest %.3fs%n",weapon.id(),count,longest);
        }
        var kick=KunaiMotion.clip("melee_doorKick");
        check(KunaiThirdPerson.kickWeight(kick,0)==0
                &&KunaiThirdPerson.kickWeight(kick,kick.duration())==0
                &&KunaiThirdPerson.kickWeight(kick,kick.duration()*.4f)>.95f,"door kick did not extend and recover");
        check(KunaiThirdPerson.kickWeight(KunaiMotion.clip("inspect"),1)==0,"non-kick moved a leg");
        networkLifetime();
        System.out.printf("PASS: %d command variants; %d actual mirrored hand/arm poses; native server clocks and lifetime; finite door kick.%n",variants,frames);
    }
    private static void greatswordSync() {
        Weapon sword=Weapon.GREATSWORD;
        for (String carry:List.of("IDLE","SPRINT","CROUCH")) {
            var track=new HeirloomPoseClient.Track(sword,carry,0,0,1.25f);
            check(HeirloomPoseNetwork.valid(sword,carry,0) && !HeirloomPoseNetwork.valid(sword,carry,1)
                    && HeirloomThirdPerson.loop(track) && HeirloomThirdPerson.duration(track)>0,"invalid carry "+carry);
        }
        for (Action action:Action.values()) {
            int count=HeroActionCatalog.variants(sword,action);
            check(!HeirloomPoseNetwork.valid(sword,action.name(),count),"extra greatsword variant "+action);
            for (int v=0;v<count;v++) {
                var track=new HeirloomPoseClient.Track(sword,action.name(),v,0,0);
                check(HeirloomPoseNetwork.valid(sword,track.clip(),v)
                        && GreatswordHands.resolve(track)==GreatswordMotion.action(action,v)
                        && HeirloomThirdPerson.loop(track)==(action==Action.SPIN),"observer mismatch "+track);
                if (action==Action.ATTACK) {
                    float contact=HeirloomCombat.contact(sword,action,v);
                    check(contact>0 && contact<HeirloomThirdPerson.duration(track),"contact outside animation "+track);
                }
            }
        }
    }
    private static void meleeSync(Weapon weapon) {
        check(weapon.available(),"missing assets for "+weapon);
        for (Action action:Action.values()) {
            String clip=action==Action.FIRST_DRAW ? "DRAW" : action.name();
            int count=HeroActionCatalog.variants(weapon,action);
            check(!HeirloomPoseNetwork.valid(weapon,clip,count),"extra variant "+weapon+"/"+action);
            for (int v=0;v<count;v++) {
                var track=new HeirloomPoseClient.Track(weapon,clip,v,0,0);
                float seconds=HeirloomThirdPerson.duration(track);
                check(HeirloomPoseNetwork.valid(weapon,clip,v) && Math.abs(seconds-duration(weapon,action,v))<1e-5
                        && HeirloomThirdPerson.loop(track)==(action==Action.SPIN),"observer mismatch "+track);
                if (action==Action.ATTACK || action==Action.HEAVY) {
                    float contact=HeirloomCombat.contact(weapon,action,v);
                    check(contact>0 && contact<seconds,"contact outside animation "+track);
                }
            }
        }
    }
    private static void pathfinderUpgrades() {
        var pathfinder=HeroState.EMPTY.select(HeroState.PATHFINDER).earn(HeroState.BLUE_EVO);
        check(pathfinder.pendingTier()==2,"Pathfinder did not unlock the current blue upgrade tier");
        pathfinder=pathfinder.blue(2).earn(HeroState.PURPLE_EVO-HeroState.BLUE_EVO);
        check(pathfinder.pendingTier()==3,"Pathfinder did not unlock the current purple upgrade tier");
        var landingGear=pathfinder.purple(1);
        check(landingGear.pathfinderPurple()==1 && landingGear.pathfinderZiplineCount(0)==1,
                "Landing Gear selection changed the base Zipline charge count");
        var feelingZippy=pathfinder.purple(2);
        check(feelingZippy.pathfinderPurple()==2 && feelingZippy.pathfinderZiplineCount(0)==2,
                "Feeling Zippy did not grant the second Zipline Gun charge");
        var grapple=HeroState.EMPTY.select(HeroState.PATHFINDER);
        check(grapple.pathfinderGrappleCount(0)==2,"Pathfinder tactical did not start with two grapple charges");
        grapple=grapple.usePathfinderGrapple(0);
        check(grapple.pathfinderGrappleCount(0)==1,"First grapple use consumed both tactical charges");
        grapple=grapple.usePathfinderGrapple(0);
        check(grapple.pathfinderGrappleCount(0)==0
                        && grapple.pathfinderGrappleCount(HeroState.PATHFINDER_TACTICAL)==2,
                "The two grapple charges did not recover on the official 20-second timer");
        feelingZippy=feelingZippy.usePathfinderZipline(0);
        check(feelingZippy.pathfinderZiplineCount(0)==1,"First Zipline use consumed both charges");
        feelingZippy=feelingZippy.usePathfinderZipline(20);
        check(feelingZippy.pathfinderZiplineCount(20)==0
                        && feelingZippy.pathfinderZiplineCount(HeroState.ULTIMATE)==1
                        && feelingZippy.pathfinderZiplineCount(HeroState.ULTIMATE+20)==2,
                "Independent Zipline recharge timers did not restore both charges");
        var saved=HeroState.CODEC.encodeStart(JsonOps.INSTANCE,feelingZippy).getOrThrow();
        var restored=HeroState.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow();
        check(restored.pathfinderPurple()==2 && restored.ziplineSpareAt()==HeroState.ULTIMATE+20,
                "Second Zipline charge was not persisted with its independent recharge timer");
        System.out.println("PASS: current Pathfinder upgrades, two grapple and Zipline charges, and cooldowns.");
    }
    private static void heroBodies() throws Exception {
        for (HumanoidArm side : HumanoidArm.values()) {
            for (boolean slim : new boolean[]{false, true}) {
                var shoulder = new Vector3f(side == HumanoidArm.LEFT ? .31f : -.31f, .125f, .018f);
                for (float x : new float[]{-.18f, -.05f, .05f, .18f}) {
                    var sourcePalm = new Vector3f(shoulder).add(x, .32f, -.11f);
                    var placedPalm = new Vector3f(sourcePalm).add(
                            HeirloomThirdPerson.translationToWrist(sourcePalm, shoulder, side, slim));
                    var expectedDirection = new Vector3f(sourcePalm).sub(shoulder).normalize();
                    float armReach = new Vector3f((side == HumanoidArm.RIGHT ? -1 : 1)
                            * (slim ? 1.75f : 2.75f) / 16f, 10f / 16f, -1.55f / 16f).length();
                    var expectedWrist = new Vector3f(shoulder).fma(armReach, expectedDirection);
                    check(placedPalm.distance(expectedWrist) < 1e-6f
                                    && placedPalm.distance(shoulder) > .5f,
                            "third-person heirloom grip collapsed to the shoulder pivot");
                }
                var sourcePalm = new Vector3f(shoulder);
                var placedPalm = new Vector3f(sourcePalm).add(
                        HeirloomThirdPerson.translationToWrist(sourcePalm, shoulder, side, slim));
                var fallback = new Vector3f((side == HumanoidArm.RIGHT ? -1 : 1)
                        * (slim ? 1.75f : 2.75f) / 16f, 10f / 16f, -1.55f / 16f);
                check(placedPalm.distance(new Vector3f(shoulder).add(fallback)) < 1e-6f,
                        "degenerate third-person grip did not use a reachable wrist direction");
            }
        }
        for (boolean crouch : new boolean[]{false, true}) {
            for (int yaw : new int[]{0, 90, -90, 180}) {
                var poses = new PoseStack();
                if (crouch) poses.translate(0f, -.125f, 0f);
                poses.mulPose(new Matrix4f().rotationY((float)Math.toRadians(180 - yaw)));
                poses.scale(-1f, -1f, 1f);
                poses.scale(.9375f, .9375f, .9375f);
                poses.translate(0f, -1.501f, 0f);
                HeroAvatarRenderer.orientAtPlayerFeet(poses, crouch);
                var model = poses.last().pose();
                var foot = model.transformPosition(new Vector3f());
                var head = model.transformPosition(new Vector3f(0, 75, 0));
                var forward = model.transformDirection(new Vector3f(0, 0, 1)).normalize();
                var expected = new Vector3f(-(float)Math.sin(Math.toRadians(yaw)), 0,
                        (float)Math.cos(Math.toRadians(yaw)));
                check(foot.length() < 1e-5f && head.distance(new Vector3f(0, 1.8f, 0)) < 1e-5f
                        && forward.distance(expected) < 1e-5f, "hero body axes or foot origin differ from player");
            }
        }
        var actions = List.of("idle", "walk", "walk_left", "walk_right", "run", "run_left", "run_right",
                "sprint", "sprint_left", "sprint_right", "jump", "land", "crouch", "slide", "melee",
                "ability", "ultimate");
        var load = HeroAnimationAssets.class.getDeclaredMethod("loadIfPresent", HeroModelAssets.HeroModel.class, String.class);
        load.setAccessible(true);
        for (int legend : new int[]{HeroState.PATHFINDER, HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE}) {
            var model = HeroModelAssets.forLegend(legend);
            check(model.boneIndex("ja_r_propHand") >= 0 && model.boneIndex("ja_l_propHand") >= 0,
                    "hero skeleton is missing a hand attachment socket: " + model.id());
            for (HumanoidArm side : HumanoidArm.values()) {
                String prefix = side == HumanoidArm.RIGHT ? "r" : "l";
                check(model.boneIndex("def_" + prefix + "_shoulder") >= 0
                                && model.boneIndex("def_" + prefix + "_elbow") >= 0
                                && model.boneIndex("def_" + prefix + "_wrist") >= 0,
                        "hero skeleton is missing a third-person heirloom arm chain: " + model.id() + "/" + prefix);
            }
            for (String action : actions)
                check(load.invoke(null, model, action) != null, "runtime cannot load " + model.id() + "/" + action);
            for (String kind : List.of("dual", "bat", "knife"))
                for (String action : List.of("idle", "walk", "run", "sprint", "crouch"))
                    check(load.invoke(null, model, "carry_" + kind + "_" + action) != null,
                            "native carry clip missing: " + model.id() + "/" + kind + "/" + action);
            for (String action : List.of("walk", "run", "sprint")) {
                float stride = HeroAnimationAssets.strideUnits(model.id(), action);
                check(stride > 0 && Float.isFinite(stride), "missing native stride " + model.id() + "/" + action);
                distanceGait(stride, HeroAnimationAssets.strideUnits(model.id(), action.equals("sprint") ? "walk" : "sprint"));
            }
            for (String action : List.of("walk", "run", "sprint")) {
                float stride = HeroAnimationAssets.strideUnits(model.id(), action);
                for (String direction : List.of("_left", "_right"))
                    check(Math.abs(stride - HeroAnimationAssets.strideUnits(model.id(), action + direction)) < 1e-4f,
                            "directional clip changed gait length: " + model.id() + "/" + action + direction);
            }
        }
        var forward = HeroAnimationAssets.directionalMix("run", 0, 0, 1);
        var right = HeroAnimationAssets.directionalMix("run", 0, -1, 0);
        var left = HeroAnimationAssets.directionalMix("run", 0, 1, 0);
        var diagonal = HeroAnimationAssets.directionalMix("run", 0, 1, 1);
        var turnedForward = HeroAnimationAssets.directionalMix("run", 90, -1, 0);
        var backward = HeroAnimationAssets.directionalMix("run", 0, 0, -1);
        var sprintForward = HeroAnimationAssets.directionalMix("sprint", 0, 0, 1);
        var sprintLeft = HeroAnimationAssets.directionalMix("sprint", 0, 1, 0);
        var sprintRight = HeroAnimationAssets.directionalMix("sprint", 0, -1, 0);
        var sprintDiagonal = HeroAnimationAssets.directionalMix("sprint", 0, 1, 1);
        check(forward.primary().equals("run") && forward.weight() == 0,
                "forward movement did not select the native forward clip");
        check(right.primary().equals("run") && right.secondary().equals("run_right")
                        && Math.abs(right.weight() - 1) < 1e-5f,
                "right movement did not select the right-strafe clip");
        check(left.primary().equals("run_left") && left.secondary().equals("run") && left.weight() == 0,
                "left movement did not select the left-strafe clip");
        check(diagonal.primary().equals("run_left") && diagonal.secondary().equals("run")
                        && Math.abs(diagonal.weight() - .5f) < 1e-5f,
                "diagonal movement did not blend forward and left clips");
        check(turnedForward.primary().equals("run") && turnedForward.weight() == 0,
                "movement was not measured relative to body yaw");
        check(backward.primary().equals("run_right") && backward.secondary().equals("run_left")
                        && Math.abs(backward.weight() - .5f) < 1e-5f,
                "backward movement did not blend the available lateral clips symmetrically");
        check(sprintForward.primary().equals("sprint") && sprintForward.secondary() == null
                        && sprintForward.weight() == 0,
                "forward sprint did not select the forward native blend");
        check(sprintLeft.primary().equals("sprint_left") && sprintLeft.secondary().equals("sprint")
                        && sprintLeft.weight() == 0
                        && sprintRight.primary().equals("sprint") && sprintRight.secondary().equals("sprint_right")
                        && Math.abs(sprintRight.weight() - 1) < 1e-5f,
                "sprint did not select the correct lateral native blend");
        check(sprintDiagonal.primary().equals("sprint_left") && sprintDiagonal.secondary().equals("sprint")
                        && Math.abs(sprintDiagonal.weight() - .5f) < 1e-5f,
                "diagonal sprint did not blend forward and left source clips");
        check(HeroAnimationAssets.crouchInterrupts("jump", true, true)
                        && HeroAnimationAssets.crouchInterrupts("land", true, true)
                        && !HeroAnimationAssets.crouchInterrupts("jump", false, true)
                        && !HeroAnimationAssets.crouchInterrupts("melee", true, true)
                        && HeroAnimationAssets.crouchSuppresses("jump", true)
                        && HeroAnimationAssets.crouchSuppresses("land", true)
                        && !HeroAnimationAssets.crouchSuppresses("melee", true),
                "crouch did not interrupt only grounded jump/land transitions");
        check(HeroAnimationAssets.crouchRequested(false, true)
                        && HeroAnimationAssets.crouchRequested(true, false)
                        && !HeroAnimationAssets.crouchRequested(false, false),
                "local shift input was not applied before the synchronized crouch render state");
        check(HeroAnimationAssets.immediateMovement(0, 0) == 0f
                        && Math.abs(HeroAnimationAssets.immediateMovement(.1, 0) - .4f) < 1e-5f
                        && HeroAnimationAssets.immediateMovement(.2, 0) > .6f
                        && HeroAnimationAssets.immediateMovement(.5, 0) == 1f,
                "movement state selection is delayed or differs from vanilla speed scaling");
        int originalLight = (10 << 20) | (3 << 4) | 7;
        int brighterLight = HeroAvatarRenderer.ambientLightFloor(originalLight);
        check(brighterLight == originalLight && HeroAvatarRenderer.ambientLightFloor(0) == 0,
                "hero lighting must preserve world darkness instead of forcing a light floor");
        check(HeroAvatarRenderer.shadeAlbedoTint(0xFFFFFFFF) == 0xFFFFFFFF
                        && HeroAvatarRenderer.shadeAlbedoTint(0x80123456) == 0x80123456,
                "Hero color must retain the source RGB and alpha without multiplying darkness");
        check(Math.abs(HeroAnimationAssets.strideUnits("pathfinder", "walk") * HeroAvatarRenderer.MODEL_SCALE - 7.7728f) < .001f,
                "Pathfinder native 57-frame walk distance differs from source");
        System.out.println("PASS: four hero meshes, 145 runtime clips including native weapon carries, world-lit albedo, and movement.");
    }
    private static void heroHandFrames() throws Exception {
        Vector3f modelDirection = new Vector3f(.2f, .7f, -.5f).normalize();
        Vector3f afterRootScale = new Vector3f(modelDirection).mul(HeroAvatarRenderer.MODEL_SCALE)
                .mul(1f, -1f, -1f);
        Vector3f recoveredDirection = HeroAvatarRenderer.rigDirection(afterRootScale).normalize();
        check(recoveredDirection.distance(modelDirection) < 1e-6f,
                "custom-rig arm aim did not undo avatar Y/Z reflection or preserve scale-free direction");
        for (int legend : new int[]{HeroState.PATHFINDER, HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE}) {
            var model = HeroModelAssets.forLegend(legend);
            for (var mesh : model.meshes()) {
                boolean tileUvs = true;
                for (int vertex = 0; vertex < mesh.vertexCount(); vertex++) {
                    float u = mesh.u(vertex), v = mesh.v(vertex);
                    tileUvs &= Float.isFinite(u) && Float.isFinite(v)
                            && u >= -1e-6f && u <= 1.000001f
                            && v >= -1e-6f && v <= 1.000001f;
                }
                check(tileUvs, "hero mesh UV escaped the clamped texture tile: " + model.id() + "/" + mesh.name());
            }
            for (HumanoidArm side : HumanoidArm.values()) {
                String prefix = side == HumanoidArm.RIGHT ? "r" : "l";
                check(model.boneIndex("def_" + prefix + "_shoulder") >= 0
                                && model.boneIndex("def_" + prefix + "_elbow") >= 0
                                && model.boneIndex("def_" + prefix + "_wrist") >= 0
                                && model.boneIndex("ja_" + prefix + "_propHand") >= 0,
                        "hero heirloom pose cannot resolve the complete arm chain: " + model.id() + "/" + prefix);

                Quaternionf parentRotation = new Quaternionf().rotationXYZ(.21f, -.37f, .18f);
                Quaternionf priorLocalRotation = new Quaternionf().rotationXYZ(-.13f, .29f, -.24f);
                Quaternionf desiredWorldRotation = new Quaternionf().rotationXYZ(.51f, .17f, -.42f);
                Matrix4f parent = new Matrix4f().translationRotateScale(new Vector3f(.2f, .8f, -.1f), parentRotation,
                        new Vector3f(1));
                Matrix4f local = new Matrix4f().translationRotateScale(new Vector3f(.03f, -.08f, .12f),
                        priorLocalRotation, new Vector3f(1));
                Quaternionf priorWorldRotation = new Quaternionf(parentRotation).mul(priorLocalRotation).normalize();
                HeroAvatarRenderer.setGlobalRotation(local, parent, desiredWorldRotation);
                Quaternionf actualWorldRotation = new Matrix4f(parent).mul(local)
                        .getUnnormalizedRotation(new Quaternionf()).normalize();
                check(Math.abs(actualWorldRotation.dot(desiredWorldRotation)) > .9999f
                                && Math.abs(actualWorldRotation.dot(priorWorldRotation)) < .999f,
                        "Apex hand-frame rotation did not reach the custom bone space: " + model.id() + "/" + prefix);
            }
        }
        for (String id : List.of("pathfinder_zipline_stand", "pathfinder_zipline_gun", "pathfinder_zipline_view",
                "pathfinder_grapple_hook", "pathfinder_grapple_bolt", "pathfinder_grapple_launcher"))
            check(!HeroModelAssets.load(id).meshes().isEmpty(), "Native prop cannot load: " + id);
        var stand = HeroModelAssets.load("pathfinder_zipline_stand");
        var standPose = new Matrix4f[stand.bones().size()];
        java.util.Arrays.setAll(standPose, ignored -> new Matrix4f());
        HeroAnimationAssets.sampleNative(stand, "idle", 0, standPose);
        var cableSocket = PathfinderNativeProps.boneTransform(stand, standPose, "def_c_start_trigger")
                .getTranslation(new Vector3f());
        check(cableSocket.y > 110 && Math.abs(cableSocket.z) < 4,
                "Native stand animation was left in the exporter Z-up coordinate frame");
        var viewModel = HeroModelAssets.load("pathfinder_zipline_view");
        var viewPose = new Matrix4f[viewModel.bones().size()];
        java.util.Arrays.setAll(viewPose, ignored -> new Matrix4f());
        for (float age : new float[]{0, .2f, .5f, 1f}) {
            HeroAnimationAssets.sampleNative(viewModel, "deploy", age, viewPose);
            var view = PathfinderNativeProps.viewTransform(viewModel, viewPose);
            var camera = PathfinderNativeProps.boneTransform(viewModel, viewPose, "jx_c_camera");
            check(view.transformPosition(camera.getTranslation(new Vector3f())).length() < 1e-5f,
                    "Deployment camera does not map to the first-person origin");
            for (boolean right : new boolean[]{true, false}) {
                var hand = PathfinderNativeProps.hand(viewModel, viewPose, view, right);
                var arm = KunaiHands.armFrame(hand, right, false, false);
                check(arm != null && hand.joint().isFinite() && hand.joint().distance(hand.elbow()) > .03f,
                        "Deployment lost its original hand track");
            }
        }
        var launcher = HeroModelAssets.load("pathfinder_grapple_launcher");
        var launcherPose = new Matrix4f[launcher.bones().size()];
        java.util.Arrays.setAll(launcherPose, ignored -> new Matrix4f());
        for (String clip : List.of("grapple_fire", "grapple_idle")) for (float time : new float[]{0, .15f, .3f, 1f}) {
            HeroAnimationAssets.sampleNative(viewModel, clip, time, viewPose);
            HeroAnimationAssets.sampleNative(launcher, clip, time, launcherPose);
            var attachment = PathfinderNativeProps.launcherTransform(viewModel, viewPose, launcher, launcherPose);
            var sourceElbow = PathfinderNativeProps.boneTransform(launcher, launcherPose, "def_l_elbow").getTranslation(new Vector3f());
            var handElbow = PathfinderNativeProps.viewTransform(viewModel, viewPose).transformPosition(
                    PathfinderNativeProps.boneTransform(viewModel, viewPose, "def_l_elbow").getTranslation(new Vector3f()));
            check(attachment.isFinite() && attachment.transformPosition(sourceElbow).distance(handElbow) < 1e-5f,
                    "Original grappling hardware left the animated first-person forearm");
            var muzzle = attachment.transformPosition(PathfinderNativeProps.boneTransform(launcher, launcherPose,
                    "def_l_grapple_teeth_base").getTranslation(new Vector3f()));
            check(muzzle.isFinite() && muzzle.length() < 2,
                    "Grapple cable muzzle does not follow the source hardware");
        }
        var gripBasis = new Matrix4f();
        HeroAvatarRenderer.gripBasis(gripBasis, new Vector3f(.2f,.4f,.6f), new Vector3f(.2f,-.6f,.6f),
                new Vector3f(0,1,0), new Vector3f(-.3f,.7f,0), true);
        check(gripBasis.getTranslation(new Vector3f()).distance(.2f,.4f,.6f) < 1e-6f
                        && gripBasis.transformDirection(new Vector3f(0,1,0)).distance(0,1,0) < 1e-6f
                        && Math.abs(gripBasis.determinant() - 1) < 1e-6f,
                "Heirloom orientation did not follow native forearm and palm axes");
        for (Weapon weapon : Weapon.values()) {
            var frame = weapon == Weapon.WRAITH_KUNAI
                    ? KunaiThirdPerson.rigFrame(KunaiMotion.clip("idle").sample(0)) : HeirloomThirdPerson.restFrame(weapon);
            for (boolean main : new boolean[]{true, false}) {
                ArmFrame source = main ? frame.mainFrame() : frame.supportFrame();
                Vector3f palm = main ? frame.mainPalm() : frame.supportPalm();
                Quaternionf rotation = new Quaternionf().rotationXYZ(.3f, -.7f, .5f);
                Vector3f origin = new Vector3f(.2f, -.6f, .1f);
                Matrix4f socket = new Matrix4f().translationRotateScale(origin, rotation, new Vector3f(.024f));
                HeroAvatarRenderer.alignGrip(socket, source, palm);
                check(socket.transformPosition(new Vector3f(palm)).distance(origin) < 1e-5f,
                        "Weapon palm left native socket: " + weapon + "/" + main);
                Quaternionf actual = socket.getUnnormalizedRotation(new Quaternionf()).mul(source.rotation()).normalize();
                check(Math.abs(actual.dot(rotation)) > .9999f, "Weapon orientation differs from hand: " + weapon);
                check(Math.abs(socket.getScale(new Vector3f()).x - 1) < 1e-5f, "Native units resized the held weapon");
            }
        }
        System.out.println("PASS: ability props and all " + Weapon.values().length + " motion tracks align to independent native hand sockets.");
    }
    private static void distanceGait(float stride, float nextStride) {
        var gait = new HeroAnimationAssets.GaitClock();
        double blocks = stride * HeroAvatarRenderer.MODEL_SCALE;
        gait.advance(10, .3 * blocks, .4 * blocks, 1);
        check(Math.abs(gait.phase(.5f, stride) - .25f) < 1e-5f, "diagonal gait distance was not interpolated");
        gait.advance(10, blocks, blocks, 1);
        check(Math.abs(gait.phase(1f, stride) - .5f) < 1e-5f, "multiple renders advanced the same walk tick");
        gait.advance(11, 0, 0, 1);
        check(Math.abs(gait.phase(1f, stride) - .5f) < 1e-5f, "stationary player continued walking");
        check(Math.abs(gait.phase(1f, nextStride) - .5f) < 1e-5f, "switching to a different stride changed foot phase");
        double nextBlocks = nextStride * HeroAvatarRenderer.MODEL_SCALE;
        gait.advance(12, nextBlocks * .5, 0, 2);
        gait.advance(13, nextBlocks * .5, 0, 2);
        check(Math.abs(gait.phase(0, nextStride) - .75f) < 1e-5f, "scaled travel or ticks between renders were lost");
        float loop = gait.phase(1, nextStride);
        check(Math.min(loop, 1 - loop) < 1e-5f, "walking the native distance did not complete the cycle");
    }
    private static void networkLifetime()throws Exception{
        var expired=KunaiNetwork.class.getDeclaredMethod("expired",KunaiNetwork.Packet.class,long.class);
        expired.setAccessible(true);
        var dimension=net.minecraft.resources.Identifier.withDefaultNamespace("overworld");
        long start=100;
        var once=new KunaiNetwork.Packet(dimension,1,KunaiNetwork.START,"inspect",start,start,0);
        long end=start+(long)Math.ceil((KunaiNetwork.clipDuration("inspect")+.20f)*20);
        check(!(boolean)expired.invoke(null,once,start),"new action expired");
        check((boolean)expired.invoke(null,once,end),"completed action retained on server");
        var looping=new KunaiNetwork.Packet(dimension,1,KunaiNetwork.START,"kunai_spin",start,start,0);
        check(!(boolean)expired.invoke(null,looping,start+100_000),"held spin expired");
        var released=new KunaiNetwork.Packet(dimension,1,KunaiNetwork.RELEASE,"kunai_spin",start,200,0);
        check(!(boolean)expired.invoke(null,released,202)&&(boolean)expired.invoke(null,released,204),
                "spin release lifetime does not preserve the recovery blend");
    }
    private HeroActionCheck(){}
}
