package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.apexduet.client.HeirloomPoseClient.Track;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.apexduet.client.Motion.Pose;

/** The same source palms, weapon skeleton and props are placed in the observed avatar's space. */
public final class HeirloomThirdPerson {
    private static final float PALM_Y = 10f / 16f;
    private static final float PALM_Z = -1.55f / 16f;
    @FunctionalInterface interface Draw { void draw(PoseStack stack, SubmitNodeCollector out, int light, boolean supportFree, int hand); }
    record Frame(Vector3f mainPalm, Vector3f supportPalm, ArmFrame mainFrame, ArmFrame supportFrame, Draw draw) {}
    record RigPose(Frame current, Frame rest, HumanoidArm main, boolean supportFree) {}
    private static final java.util.Map<dev.apexduet.hero.HeroActionCatalog.Weapon, Frame> REST = new java.util.EnumMap<>(dev.apexduet.hero.HeroActionCatalog.Weapon.class);
    private record Source(Track track, Frame frame, HumanoidArm main, boolean slim, boolean supportFree) {}
    private record Placement(Source source, Matrix4f basis, Vector3f main, Vector3f support) {}
    private static final RenderStateDataKey<Source> SOURCE = RenderStateDataKey.create(() -> "apexduet:heirloom_source");
    private static final RenderStateDataKey<Placement> PLACEMENT = RenderStateDataKey.create(() -> "apexduet:heirloom_placement");

    static RigPose rigPose(AvatarRenderState state) {
        Source source = ((FabricRenderState)(Object)state).getData(SOURCE);
        return source == null ? KunaiThirdPerson.rigPose(state)
                : new RigPose(source.frame, restFrame(source.track.weapon()), source.main, source.supportFree);
    }

    static Frame restFrame(dev.apexduet.hero.HeroActionCatalog.Weapon weapon) {
        return REST.computeIfAbsent(weapon, key -> {
            if (key == dev.apexduet.hero.HeroActionCatalog.Weapon.BUTTERFLY_KNIFE) return OctanePov.restFrame();
            String clip = switch (key) {
                case DUET -> "REST";
                case FOX_BLADES, DORSAL_DAGGER, SERPENT_STING, PRISM_KUNAI, GREATSWORD, RAIKIRI, SHADOW_HOOK -> "IDLE";
                case GRAND_SLAM -> "3";
                case RAPTOR_CLAW -> "idle_01";
                default -> throw new IllegalArgumentException(key.id());
            };
            return frame(new Track(key, clip, 0, 0, 0), null, 0, false);
        });
    }

    public static void extract(Avatar avatar, AvatarRenderState state, float partial) {
        Source source = null;
        if (avatar instanceof Player player && player.isAlive() && !player.isSpectator()
                && SupplyReserveClient.view(player, partial) == null && !player.isUsingItem() && !player.isSleeping()) {
            Track track = HeirloomPoseClient.view(player, partial);
            if (track != null) {
                if (player instanceof LocalPlayer local) partial = HeirloomClock.partial(local, partial);
                boolean slim = state.skin != null && state.skin.model() == PlayerModelType.SLIM;
                boolean support = player.getOffhandItem().isEmpty();
                if (track.weapon() == dev.apexduet.hero.HeroActionCatalog.Weapon.BUTTERFLY_KNIFE
                        && OctanePov.observed(player, partial) != null) support = false;
                Frame frame = frame(track, player, partial, slim);
                if (frame != null) source = new Source(track, frame, state.mainArm, slim, support);
            }
        }
        var data = (FabricRenderState) (Object) state;
        data.setData(SOURCE, source); data.setData(PLACEMENT, null);
    }
    /** Return the cached third-person hand frame without changing its authored coordinates. */
    static ArmFrame armFrame(AvatarRenderState state, HumanoidArm arm) {
        var data = (FabricRenderState) (Object) state;
        Source source = data.getData(SOURCE);
        if (source == null || state.isSpectator) return null;
        boolean main = arm == source.main;
        if (!main && !source.supportFree) return null;
        return main ? source.frame.mainFrame : source.frame.supportFrame;
    }

    /** Resolve the same absolute arm rotation used by the vanilla third-person arm pose. */
    static Quaternionf armRotation(AvatarRenderState state, HumanoidArm arm, Vector3f pivot, Vector3f target) {
        var data = (FabricRenderState) (Object) state;
        Source source = data.getData(SOURCE);
        if (source == null || state.isSpectator) return null;
        boolean main = arm == source.main;
        if (!main && !source.supportFree) return null;
        ArmFrame frame = armFrame(state, arm);
        if (frame == null) return null;
        return resolveArmRotation(arm, new Vector3f(target).sub(pivot), frame, source.slim, source.main);
    }

    static Quaternionf resolveArmRotation(HumanoidArm arm, Vector3f direction, ArmFrame frame,
                                           boolean slim, HumanoidArm mainArm) {
        float sign = mainArm == HumanoidArm.RIGHT ? -1 : 1;
        Matrix4f basis = new Matrix4f().translation(0, .02f, .12f).scale(sign, -1, 1);
        return aimRotation(arm, new Vector3f(), direction, frame, basis, slim);
    }

    static boolean customArmPoseSupported(dev.apexduet.hero.HeroActionCatalog.Weapon weapon) {
        return switch (weapon) {
            case DUET, FOX_BLADES, GRAND_SLAM, BUTTERFLY_KNIFE, DORSAL_DAGGER, RAPTOR_CLAW, SERPENT_STING -> true;
            case PRISM_KUNAI, GREATSWORD, RAIKIRI, SHADOW_HOOK -> true;
            case WRAITH_KUNAI -> false;
        };
    }
    public static void poseArms(HumanoidModel<?> model, AvatarRenderState state) {
        if (HeroAvatarRenderer.customBody(state)) return;
        Placement placement = place(model, state);
        if (placement == null) return;
        Source source = placement.source;
        aim(model.getArm(source.main), source.main, placement.main, source.frame.mainFrame, placement.basis, source.slim);
        if (source.supportFree) aim(model.getArm(source.main.getOpposite()), source.main.getOpposite(), placement.support,
                source.frame.supportFrame, placement.basis, source.slim);
        if (kick(source.track)) {
            float progress = source.track.time() / Math.max(.01f, duration(source.track));
            float weight = Motion.smooth(progress / .34f) * (1 - Motion.smooth((progress - .48f) / .42f));
            ModelPart leg = source.main == HumanoidArm.RIGHT ? model.rightLeg : model.leftLeg;
            leg.xRot += (-1.42f - leg.xRot) * weight;
        }
    }
    public static boolean heldItem(HumanoidModel<?> model, AvatarRenderState state, HumanoidArm arm,
                                   PoseStack stack, SubmitNodeCollector out, int light) {
        if (PathfinderNativeProps.deploying(state)) return true;
        // The model submit pass has now evaluated the selected Apex rig. Rebuild the
        // placement here so an earlier vanilla-arm fallback cannot pin the weapon away
        // from the animated hero hand socket.
        Source heroSource = ((FabricRenderState)(Object)state).getData(SOURCE);
        if (heroSource != null && HeroAvatarRenderer.customBody(state)) {
            if (arm != heroSource.main) return heroSource.track.weapon().dual() && heroSource.supportFree;
            Frame frame = heroSource.frame;
            int hands = heroSource.track.weapon().dual() && heroSource.supportFree ? 2 : 1;
            for (int h = 0; h < hands; h++) {
                HumanoidArm side = h == 0 ? heroSource.main : heroSource.main.getOpposite();
                Matrix4f socket = new Matrix4f();
                if (!HeroAvatarRenderer.heirloomSocket(state, side, h == 0 ? frame.mainFrame : frame.supportFrame,
                        h == 0 ? frame.mainPalm : frame.supportPalm, socket)) continue;
                stack.pushPose();
                model.root().translateAndRotate(stack);
                stack.mulPose(socket);
                frame.draw.draw(stack, out, light, heroSource.supportFree, h);
                stack.popPose();
            }
            return true;
        }
        Placement placement = place(model, state, true);
        if (placement == null) return false;
        Source source = placement.source;
        if (arm != source.main) return source.track.weapon().dual() && source.supportFree;
        stack.pushPose();
        model.root().translateAndRotate(stack);
        stack.mulPose(placement.basis);
        source.frame.draw.draw(stack, out, light, source.supportFree, -1);
        stack.popPose();
        return true;
    }
    private static Placement place(HumanoidModel<?> model, AvatarRenderState state) {
        return place(model, state, false);
    }
    private static Placement place(HumanoidModel<?> model, AvatarRenderState state, boolean refresh) {
        var data = (FabricRenderState) (Object) state;
        Source source = data.getData(SOURCE);
        if (source == null || state.isSpectator) return null;
        Placement prior = data.getData(PLACEMENT);
        if (prior != null && !refresh) return prior;
        float sign = source.main == HumanoidArm.RIGHT ? -1 : 1;
        var basis = new Matrix4f().translation(0, .02f, .12f).scale(sign, -1, 1);
        var main = basis.transformPosition(source.frame.mainPalm, new Vector3f());
        var support = basis.transformPosition(source.frame.supportPalm, new Vector3f());
        var arm = model.getArm(source.main);
        var shoulder = new Vector3f(arm.x / 16f, arm.y / 16f, arm.z / 16f);
        Vector3f adjustment = translationToWrist(main, shoulder, source.main, source.slim);
        main.add(adjustment); support.add(adjustment);
        basis.setTranslation(basis.m30() + adjustment.x, basis.m31() + adjustment.y, basis.m32() + adjustment.z);
        var result = new Placement(source, basis, main, support);
        data.setData(PLACEMENT, result); return result;
    }
    static Vector3f translationToWrist(Vector3f sourcePalm, Vector3f shoulder, HumanoidArm side, boolean slim) {
        float sign = side == HumanoidArm.RIGHT ? -1 : 1;
        var reach = new Vector3f(sign * (slim ? 1.75f : 2.75f) / 16f, PALM_Y, PALM_Z);
        var direction = new Vector3f(sourcePalm).sub(shoulder);
        if (direction.lengthSquared() < 1e-8f) direction.set(reach);
        var targetWrist = new Vector3f(shoulder).fma(reach.length(), direction.normalize());
        return targetWrist.sub(sourcePalm);
    }
    private static void aim(ModelPart arm, HumanoidArm side, Vector3f target, ArmFrame frame, Matrix4f basis, boolean slim) {
        Quaternionf rotation = aimRotation(side, new Vector3f(arm.x / 16f, arm.y / 16f, arm.z / 16f),
                target, frame, basis, slim);
        if (rotation == null) return;
        var angles = rotation.getEulerAnglesZYX(new Vector3f());
        arm.xRot = angles.x; arm.yRot = angles.y; arm.zRot = angles.z;
    }
    private static Quaternionf aimRotation(HumanoidArm side, Vector3f pivot, Vector3f target,
                                           ArmFrame frame, Matrix4f basis, boolean slim) {
        float sign = side == HumanoidArm.RIGHT ? -1 : 1;
        var palm = new Vector3f(sign * (slim ? 1.75f : 2.75f) / 16f, PALM_Y, PALM_Z).normalize();
        var direction = new Vector3f(target).sub(pivot);
        if (direction.lengthSquared() < 1e-8f) return null;
        direction.normalize();
        var rotation = new Quaternionf().rotationTo(palm, direction);
        if (frame != null) {
            var authored = basis.transformDirection(new Vector3f(frame.xx(), frame.xy(), frame.xz()));
            var current = rotation.transform(new Vector3f(1, 0, 0));
            authored.fma(-authored.dot(direction), direction); current.fma(-current.dot(direction), direction);
            if (authored.lengthSquared() > 1e-8f && current.lengthSquared() > 1e-8f) {
                authored.normalize(); current.normalize();
                float twist = (float) Math.atan2(direction.dot(new Vector3f(current).cross(authored)), current.dot(authored));
                rotation.rotateAxis(twist, palm);
            }
        }
        return rotation;
    }
    private static Vector3f point(Pose pose) { return new Vector3f(pose.x(), pose.y(), pose.z()); }
    static Frame frame(Track track, Player player, float partial, boolean slim) {
        return switch (track.weapon()) {
            case DUET -> duet(track, player, partial);
            case FOX_BLADES -> fox(track, player, partial);
            case PRISM_KUNAI -> PrismHands.frame(track, player);
            case GREATSWORD -> GreatswordHands.frame(track, player);
            case RAIKIRI -> RaikiriHands.frame(track, player);
            case SHADOW_HOOK -> ShadowHookHands.frame(track, player);
            case GRAND_SLAM -> bat(track);
            case BUTTERFLY_KNIFE -> OctanePov.thirdPersonFrame(track, player, partial);
            case DORSAL_DAGGER -> dorsal(track, player, partial);
            case RAPTOR_CLAW -> raptor(track, player, partial, slim);
            case SERPENT_STING -> serpent(track, player, partial, slim);
            default -> throw new IllegalArgumentException(track.weapon().id());
        };
    }
    static boolean loop(Track track) {
        return switch (track.weapon()) {
            case DUET -> track.clip().equals("REST");
            case GREATSWORD -> switch (track.clip()) {
                case "IDLE", "SPRINT", "CROUCH", "SPIN" -> true;
                default -> false;
            };
            case FOX_BLADES, DORSAL_DAGGER, SERPENT_STING, PRISM_KUNAI, RAIKIRI, SHADOW_HOOK -> track.clip().equals("IDLE") || track.clip().equals("SPIN");
            case GRAND_SLAM -> track.clip().equals("3") && track.variant() != GrandSlamRetail.HOLSTER;
            case BUTTERFLY_KNIFE -> track.clip().equals("0") || track.clip().equals("4");
            case RAPTOR_CLAW -> RaptorClawMotion.clip(track.clip()).loop();
            default -> false;
        };
    }
    static float duration(Track track) {
        return switch (track.weapon()) {
            case DUET -> Motion.duration(Motion.Clip.valueOf(track.clip()), track.variant());
            case FOX_BLADES -> FoxBladeMotion.duration(FoxBladeMotion.Clip.valueOf(track.clip()));
            case PRISM_KUNAI -> PrismMotion.resolve(track).duration();
            case GREATSWORD -> GreatswordHands.resolve(track).duration();
            case RAIKIRI -> RaikiriMotion.resolve(track).duration();
            case SHADOW_HOOK -> ShadowHookMotion.resolve(track).duration();
            case GRAND_SLAM -> GrandSlamRetail.duration(Integer.parseInt(track.clip()), track.variant());
            case BUTTERFLY_KNIFE -> new float[]{.533333f,1.933333f,7.933333f,19.966667f,5.5f,.833333f}[Integer.parseInt(track.clip())];
            case DORSAL_DAGGER -> DorsalDaggerMotion.duration(DorsalDaggerMotion.Clip.valueOf(track.clip()), track.variant());
            case RAPTOR_CLAW -> RaptorClawMotion.clip(track.clip()).duration();
            case SERPENT_STING -> SerpentStingMotion.duration(SerpentStingMotion.Clip.valueOf(track.clip()), track.variant());
            default -> 0;
        };
    }
    private static boolean kick(Track track) {
        return switch (track.weapon()) {
            case DUET -> track.clip().equals("STRIKE") && track.variant() == 9;
            case GRAND_SLAM -> track.clip().equals("1") && track.variant() == 11;
            case DORSAL_DAGGER -> track.clip().equals("ATTACK") && track.variant() == 4;
            case GREATSWORD -> track.clip().equals("ATTACK") && track.variant() == 7;
            case SERPENT_STING -> track.clip().equals("ATTACK") && track.variant() == 10;
            default -> false;
        };
    }
    private static Frame duet(Track track, Player player, float partial) {
        var clip = Motion.Clip.valueOf(track.clip()); int variant = track.variant(); float time = track.time();
        Pose[] hands = new Pose[2], blades = new Pose[2];
        for (int h = 0; h < 2; h++) {
            boolean right = h == 0;
            Pose carry = player != null && player.isCrouching() ? right ? Motion.LOW_R : Motion.LOW_L
                    : player != null && player.isSprinting() ? right ? Motion.RUN_R : Motion.RUN_L : right ? Motion.R : Motion.L;
            if (clip == Motion.Clip.DUET_RETAIL_INSPECT) {
                hands[h] = DuetRetailInspect.wrist(variant, right, time);
                blades[h] = DuetRetailInspect.blade(variant, right, time);
            } else if (player instanceof LocalPlayer) {
                carry = DuetClient.carry.pose(right, partial, (player.tickCount + partial) * .05f);
                hands[h] = FirstPerson.wristPose(clip, right, time, variant, carry);
                blades[h] = FirstPerson.weaponPose(clip, right, time, variant, hands[h]);
            } else {
                var captured = HeirloomCapture.duet(clip, right, time, variant);
                hands[h] = clip == Motion.Clip.REST ? carry : captured == null ? Motion.pose(clip, right, time, variant) : captured.twin(right);
                blades[h] = Motion.bladePose(clip, right, time, variant, hands[h]);
                if (captured != null) { var delta = captured.grip().sub(right ? captured.main() : captured.support());
                    blades[h] = hands[h].shift(delta.x,delta.y,delta.z,0,0,0); }
            }
        }
        return new Frame(point(hands[0]), point(hands[1]), ArmFrame.at(hands[0],true,false), ArmFrame.at(hands[1],false,false),
                (stack,out,light,free,hand) -> {
                    if (clip == Motion.Clip.DUET_RETAIL_INSPECT) { DuetRetailInspect.thirdPerson(stack,out,light,variant,time,free,hand); return; }
                    for (int h=0;h<(free?2:1);h++) { if(hand>=0 && h!=hand) continue; boolean right=h==0;
                        if (InspectProps.active(clip,time)) {
                            if (clip==Motion.Clip.TOAST&&!right) {
                                FirstPerson.prop(stack,out,light,Mesh.BOTTLE,InspectProps.pose(InspectProps.Part.BOTTLE,clip,time,hands[h]));
                                FirstPerson.prop(stack,out,light,Mesh.CORK,InspectProps.pose(InspectProps.Part.CORK,clip,time,hands[h]));
                            } else if (clip==Motion.Clip.TOAST&&InspectProps.sabre(time)) FirstPerson.blade(stack,out,light,blades[h]);
                            else if (clip!=Motion.Clip.TOAST&&right) FirstPerson.prop(stack,out,light,time<InspectProps.BITE?Mesh.FOOD:Mesh.STICKS,hands[h]);
                        } else FirstPerson.blade(stack,out,light,blades[h]);
                    }
                });
    }
    private static Frame fox(Track track, Player player, float partial) {
        var clip = FoxBladeMotion.Clip.valueOf(track.clip()); float time=track.time();
        Pose[] hands=new Pose[2], blades=new Pose[2];
        for(int h=0;h<2;h++){boolean right=h==0;
            hands[h]=player instanceof LocalPlayer local?FoxBladeHands.displayed(false,right,time,local,partial):FoxBladeMotion.pose(clip,right,time);
            blades[h]=player instanceof LocalPlayer local?FoxBladeHands.displayed(true,right,time,local,partial):FoxBladeMotion.blade(clip,right,time);
        }
        FoxBladeVfx.Wrist[] history=new FoxBladeVfx.Wrist[2];
        for(int h=0;h<2;h++){
            boolean right=h==0;
            history[h]=player instanceof LocalPlayer?FoxBladeHands.bladeHistory(right):t->FoxBladeMotion.blade(clip,right,t);
        }
        return new Frame(point(hands[0]),point(hands[1]),FoxBladeTurn.arm(hands[0],true,false),FoxBladeTurn.arm(hands[1],false,false),
                (stack,out,light,free,hand)->{for(int h=0;h<(free?2:1);h++){if(hand>=0 && h!=hand)continue;boolean right=h==0;Pose blade=blades[h];
                    FoxBladeEffects.trail(stack,out,clip,right,time,history[h]);
                    stack.pushPose();stack.translate(blade.x(),blade.y(),blade.z());stack.rotate(blade.rotation());
                    float scale=FoxBladeMotion.SCALE;stack.scale(scale,scale,scale);
                    FoxBladeItemModel.submitBlade(stack,out,light,right,clip,time,clip==FoxBladeMotion.Clip.REDRAW);
                    FoxBladeEffects.aura(stack,out,clip,right,time,clip==FoxBladeMotion.Clip.REDRAW);stack.popPose();
                }});
    }
    private static Frame bat(Track track) {
        int group=Integer.parseInt(track.clip()),variant=track.variant();float time=track.time();
        var sample=GrandSlamRetail.sample(group,variant,time);var rig=sample.bat();
        Vector3f angles=sample.orientation().getEulerAnglesZYX(new Vector3f()).mul(180f/(float)Math.PI);
        ArmFrame main=ArmFrame.atAnimated(new Pose(sample.main().x,sample.main().y,sample.main().z,
                angles.z,angles.y,angles.x),true,false);
        ArmFrame support=ArmFrame.atAnimated(new Pose(sample.support().x,sample.support().y,sample.support().z,
                angles.z,angles.y,angles.x),false,false);
        return new Frame(sample.main(),sample.support(),main,support,(stack,out,light,free,hand)->{
            int inspect=group==GrandSlamRetail.INSPECT?variant:-1;
            GrandSlamProps.weapon(stack,out,light,rig,inspect,time,time,group!=GrandSlamRetail.MOVE,
                    group==GrandSlamRetail.DRAW&&variant==0?GrandSlamMotion.window(.51f,.75f,1.18f,1.55f,time):0);
            if(inspect>=0)GrandSlamProps.inspection(stack,out,light,inspect,time,rig);
            if(group==GrandSlamRetail.HIT)GrandSlamProps.sweep(stack,out,variant,time);
        });
    }
    private static Frame dorsal(Track track, Player player, float partial) {
        var clip=DorsalDaggerMotion.Clip.valueOf(track.clip());int variant=track.variant();float time=track.time();
        float low=player!=null&&player.isCrouching()?1:0,run=player!=null&&player.isSprinting()?1:0;
        var raw=player instanceof LocalPlayer local?DorsalDaggerHands.displayed(local,DorsalDaggerHands.age(local,partial),partial)
                :clip==DorsalDaggerMotion.Clip.SPIN?DorsalDaggerSpin.sample(variant,time):DorsalDaggerMotion.sample(clip,variant,time,0,low,run);
        var sample=DorsalDaggerView.adapt(raw,low,run);
        var joints=player instanceof LocalPlayer local?DorsalDaggerHands.skinAt(local,DorsalDaggerHands.age(local,partial),partial)
                :clip==DorsalDaggerMotion.Clip.SPIN?DorsalDaggerSpin.skin(variant,time):DorsalDaggerMotion.skin(clip,variant,time,low,run);
        float clock=clip==DorsalDaggerMotion.Clip.SPIN?DorsalDaggerSpin.clock(variant,time):time;
        var effects=DorsalDaggerEffectState.forAction(clip,variant,clock);Pose blade=sample.knife();
        return new Frame(point(sample.hand()),point(sample.support()),DorsalDaggerView.arm(sample.hand(),true,false),
                DorsalDaggerView.arm(sample.support(),false,false),(stack,out,light,free,hand)->{
                    DorsalDaggerFx.submitRelease(stack,out,effects,clock,blade);
                    stack.pushPose();stack.translate(blade.x(),blade.y(),blade.z());stack.rotate(blade.rotation());
                    float scale=DorsalDaggerItemModel.FIRST_PERSON_SCALE;stack.scale(scale,scale,scale);
                    DorsalDaggerSkin.submit(stack,out,sample.energy(),effects,joints);
                    DorsalDaggerFx.submit(stack,out,effects,clip,variant,clock,joints);stack.popPose();
                });
    }
    private static Frame raptor(Track track, Player player, float partial, boolean slim) {
        var clip=RaptorClawMotion.clip(track.clip());float time=track.time();
        var sample=player instanceof LocalPlayer local?RaptorClawHands.current(local,partial):clip.sample(time);
        var holo=clip.hologram(time);float opacity=holo==null?0:Motion.smooth((time-.68f)/.27f)*Motion.smooth((clip.duration()-.38f-time)/.4f);
        var smear=clip.smear(time);
        ArmFrame main=RaptorClawHands.armFrame(sample.right(),true,false,slim);
        ArmFrame support=RaptorClawHands.armFrame(sample.left(),false,false,slim);
        return new Frame(new Vector3f(sample.right().joint()),new Vector3f(sample.left().joint()),main,support,(stack,out,light,free,hand)->{
            RaptorClawItemModel.draw(stack,out,sample,holo,opacity,smear);
            if(clip.name().equals("inspect_cellspin"))RaptorClawItemModel.drawCell(stack,out,light,sample,time,clip.duration());
        });
    }
    private static Frame serpent(Track track, Player player, float partial, boolean slim) {
        var clip=SerpentStingMotion.Clip.valueOf(track.clip());int variant=track.variant();float time=track.time();
        float low=player!=null&&player.isCrouching()?1:0,run=player!=null&&player.isSprinting()?1:0;
        var sample=player instanceof LocalPlayer local?SerpentStingHands.current(local,partial):SerpentStingMotion.sample(clip,variant,time,0,low,run);
        var joints=player instanceof LocalPlayer local?SerpentStingHands.currentSkin(local,partial,low,run):SerpentStingMotion.skin(clip,variant,time,low,run);
        ArmFrame main=SerpentStingHands.armFrame(sample.hand(),true,false,slim,true);
        ArmFrame support=SerpentStingHands.armFrame(sample.support(),false,false,slim,false);
        return new Frame(point(sample.hand()),point(sample.support()),main,support,(stack,out,light,free,hand)->{
            SerpentStingNativeFx.submit(stack,out,clip,variant,time,low,run);
            SerpentStingItemModel.submitHeld(stack,out,light,OverlayTexture.NO_OVERLAY,sample.knife(),sample.energy(),0,time,joints);
            if(clip==SerpentStingMotion.Clip.INSPECT){
                SerpentStingProps.submit(stack,out,light,OverlayTexture.NO_OVERLAY,variant,time,sample);
                SerpentStingHologram.submit(stack,out,light,OverlayTexture.NO_OVERLAY,variant,time,sample);
            }
        });
    }
    private HeirloomThirdPerson() {}
}
