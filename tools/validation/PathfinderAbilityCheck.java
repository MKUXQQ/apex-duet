package dev.apexduet.hero;

import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

/** Offline check for the authoritative rope-length constraint used by Pathfinder's grapple. */
public final class PathfinderAbilityCheck {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        Vec3 anchor = Vec3.ZERO;
        var taut = PathfinderAbilities.tetherStep(anchor, new Vec3(12, 0, 0), new Vec3(3, 4, -2), 10);
        if (taut.correction().x >= 0 || taut.correction().length() > .650001)
            throw new AssertionError("Taut tether did not pull back toward its anchor within the per-tick correction limit");
        if (taut.velocity().x > 1e-9 || Math.abs(taut.velocity().y - 4) > 1e-9
                || Math.abs(taut.velocity().z + 2) > 1e-9)
            throw new AssertionError("Taut tether must remove outward speed while preserving tangential motion");

        Vec3 slackVelocity = new Vec3(1, -2, 3);
        var slack = PathfinderAbilities.tetherStep(anchor, new Vec3(8, 0, 0), slackVelocity, 10);
        if (!slack.correction().equals(Vec3.ZERO) || !slack.velocity().equals(slackVelocity))
            throw new AssertionError("Slack tether must not pull or alter free motion");

        Vec3 origin = new Vec3(1, 2, 3), target = new Vec3(18, 2, 3);
        if (!PathfinderAbilities.hookProjectilePosition(origin, target, 100, 100,
                    PathfinderAbilities.GRAPPLE_SPEED_PER_TICK).equals(origin)
                || PathfinderAbilities.hookProjectilePosition(origin, target, 100, 101,
                    PathfinderAbilities.GRAPPLE_SPEED_PER_TICK).distanceTo(origin) > PathfinderAbilities.GRAPPLE_SPEED_PER_TICK + 1e-9
                || PathfinderAbilities.grappleFlightTicks(origin.distanceTo(target)) != 5
                || PathfinderAbilities.hookProjectilePosition(origin, target, 100, 105,
                    PathfinderAbilities.GRAPPLE_SPEED_PER_TICK).distanceTo(target) > 1e-9)
            throw new AssertionError("Hook projectile must advance at fixed speed and stop at its impact point");
        if (!PathfinderAbilities.validGrappleImpact(.45)
                || !PathfinderAbilities.validGrappleImpact(21)
                || PathfinderAbilities.validGrappleImpact(.449)
                || PathfinderAbilities.validGrappleImpact(21.01)
                || !PathfinderAbilities.blockTargetReached(true, false, 5, 5)
                || PathfinderAbilities.blockTargetReached(false, false, 5, 5)
                || PathfinderAbilities.blockTargetReached(true, true, 5, 5)
                || !PathfinderAbilities.grappleMissed(false, 5, 5)
                || PathfinderAbilities.grappleMissed(true, 5, 5)
                || !PathfinderAbilities.grappleFlightShouldEnd(true, false, 4, 5)
                || PathfinderAbilities.grappleFlightShouldEnd(false, false, 4, 5)
                || !PathfinderAbilities.grappleFlightShouldEnd(false, false, 5, 5)
                || !PathfinderAbilities.entityBeforeBlock(1.0, 1.5)
                || PathfinderAbilities.entityBeforeBlock(1.5, 1.0)
                || PathfinderAbilities.entityBeforeBlock(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)
                || !PathfinderAbilities.shouldReleaseForCrouch(true)
                || PathfinderAbilities.shouldReleaseForCrouch(false)
                || !PathfinderAbilities.canSuperGrapple(true, true, false, true)
                || PathfinderAbilities.canSuperGrapple(false, true, false, true)
                || PathfinderAbilities.canSuperGrapple(true, true, false, false))
            throw new AssertionError("Hook impact range or miss/timeout transition is incorrect");

        var swing = PathfinderAbilities.swingStep(Vec3.ZERO, new Vec3(10, 0, 0),
                new Vec3(2, 0, 3), new Vec3(0, 0, 1), 9.9);
        if (swing.correction().length() > .650001 || swing.velocity().x >= 0
                || swing.velocity().x < -.101 || swing.velocity().z <= 3)
            throw new AssertionError("Swing constraint removed tangential momentum or failed to correct outward motion");
        Vec3 cableSideInput = PathfinderAbilities.directionalInput(false, false, true, false, 0);
        Vec3 cableForwardInput = PathfinderAbilities.directionalInput(true, false, false, false, 0);
        if (PathfinderAbilities.ziplineInputAlong(cableForwardInput, true, false, false, false, 0) <= .99
                || PathfinderAbilities.ziplineInputAlong(cableForwardInput, false, true, false, false, 0) >= -.99
                || PathfinderAbilities.ziplineInputAlong(cableSideInput, false, false, true, false, 0) <= .99
                || PathfinderAbilities.ziplineInputAlong(cableSideInput, false, false, false, true, 0) >= -.99)
            throw new AssertionError("Zipline forward/back and lateral input must reverse consistently along the cable");
        var sideSteeredSwing = PathfinderAbilities.swingStep(Vec3.ZERO, new Vec3(10, 0, 0), Vec3.ZERO,
                new Vec3(1, 0, 0), new Vec3(0, 0, 1), 9.9);
        if (sideSteeredSwing.velocity().z <= 0)
            throw new AssertionError("WASD input tangent to the hook radius must steer the swing while radial view input is projected out");
        Vec3 superLaunch = PathfinderAbilities.superGrappleImpulse(new Vec3(0, 0, 1),
                new Vec3(0, 0, 1), new Vec3(0, 0, 10), Vec3.ZERO);
        if (superLaunch.y < .62 || superLaunch.z <= 1
                || !PathfinderAbilities.canSuperGrapple(true, true, false, true, 10, 14)
                || PathfinderAbilities.canSuperGrapple(true, true, false, true, 10, 15)
                || PathfinderAbilities.canSuperGrapple(true, true, false, true, 10, 9)
                || !PathfinderAbilities.shouldReleaseAtAnchor(10, 14, new Vec3(.47, 1.2, 0),
                    new AABB(-.3,0,-.3,.3,1.8,.3))
                || PathfinderAbilities.shouldReleaseAtAnchor(10, 14, new Vec3(1.2, 1.2, 0),
                    new AABB(-.3,0,-.3,.3,1.8,.3))
                || PathfinderAbilities.shouldReleaseAtAnchor(10, 14, new Vec3(0,3,0),
                    new AABB(-.3,0,-.3,.3,1.8,.3))
                || PathfinderAbilities.reelRope(10) >= 10
                || Math.abs(PathfinderAbilities.reelRope(10) - 9.955) > 1e-9
                || Math.abs(PathfinderAbilities.reelRope(0) - .45) > 1e-9)
            throw new AssertionError("Super grapple must preserve swing velocity and ground release must avoid early latch cancellation");

        var heldHook = new PathfinderAbilities.Grapple(null, Vec3.ZERO, new Vec3(0,12,0), 0,
                new Vec3(0,1.1,0), true);
        heldHook.latch(3, new Vec3(0,1.1,0));
        if (!heldHook.boostJump(4) || heldHook.boostJump(5) || !heldHook.attached()
                || heldHook.expiresAt != Long.MAX_VALUE || heldHook.boostJump(200))
            throw new AssertionError("Ground take-off must boost once while retaining the latch and its lifetime");
        var lateJumpHook = new PathfinderAbilities.Grapple(null, Vec3.ZERO, new Vec3(0,12,0), 0,
                new Vec3(0,1.1,0), true);
        lateJumpHook.latch(3, new Vec3(0,1.1,0));
        if (lateJumpHook.boostJump(20) || !lateJumpHook.attached())
            throw new AssertionError("An ordinary late jump must not delete an active hook");
        for (int tick=0; tick<5; tick++)
            if (heldHook.releaseForView(new Vec3(0,1.1,0), new Vec3(0,-1,0)))
                throw new AssertionError("A brief view change must not instantly break an attached grapple");
        if (heldHook.releaseForView(new Vec3(0,1.1,0), new Vec3(0,1,0)))
            throw new AssertionError("Looking back at the anchor must reset view-release hysteresis");
        for (int tick=0; tick<6; tick++)
            if (heldHook.releaseForView(new Vec3(0,1.1,0), new Vec3(0,-1,0)) != (tick==5))
                throw new AssertionError("A sustained turn away must still release the grapple after six ticks");
        for (int tick=4; tick<603; tick++) {
            if (tick >= heldHook.expiresAt
                    || PathfinderAbilities.shouldReleaseAtAnchor(heldHook.attachedAt,tick,heldHook.anchor,
                        new AABB(-.3,0,-.3,.3,1.8,.3))
                    || PathfinderAbilities.shouldReleaseForView(new Vec3(0,1.62,0),heldHook.anchor,new Vec3(0,1,0)))
                throw new AssertionError("Looking at a distant airborne anchor must keep a latch past five seconds");
        }
        Vec3 initialPull = PathfinderAbilities.grappleLaunchImpulse(Vec3.ZERO, new Vec3(10, 0, 0), Vec3.ZERO, 10);
        if (initialPull.x < 0.95 || Math.abs(initialPull.y) > 1e-8
                || PathfinderAbilities.grappleLaunchImpulse(Vec3.ZERO, new Vec3(4,-5,0), Vec3.ZERO, 6).y >= 0
                || !PathfinderAbilities.shouldReleaseForView(Vec3.ZERO, new Vec3(1,0,0), new Vec3(-1,0,0))
                || PathfinderAbilities.shouldReleaseForView(Vec3.ZERO, new Vec3(1,0,0), new Vec3(0,0,1)))
            throw new AssertionError("Hook tension must follow its anchor without an invented upward float, and release behind the view cone");

        Vec3 liftAnchor = new Vec3(9, 12, 0), liftCenter = new Vec3(0, 1.1, 0), liftVelocity = Vec3.ZERO;
        double liftLength = liftAnchor.distanceTo(liftCenter) + 1;
        for (int tick = 0; tick < 20; tick++) {
            liftVelocity = liftVelocity.add(0, -.08, 0).scale(.98);
            var pulled = PathfinderAbilities.grapplePullStep(liftAnchor, liftCenter, liftVelocity,
                    liftAnchor.subtract(liftCenter).normalize(), Vec3.ZERO, liftLength);
            liftVelocity = pulled.velocity();
            liftCenter = liftCenter.add(liftVelocity).add(pulled.correction());
            liftLength = PathfinderAbilities.reelRope(liftLength);
        }
        if (liftCenter.y < 4 || liftCenter.x < 2 || liftCenter.distanceTo(liftAnchor) > 11)
            throw new AssertionError("A stationary grounded rider must lift toward a high anchor against gravity, including slack cable");
        var groundPull = PathfinderAbilities.grapplePullStep(new Vec3(10, 1.1, 0), new Vec3(0, 1.1, 0),
                Vec3.ZERO, new Vec3(1, 0, 0), Vec3.ZERO, 20);
        if (groundPull.velocity().x < .15 || Math.abs(groundPull.velocity().y) > 1e-9)
            throw new AssertionError("Reeling slack cable must pull along its anchor without adding free upward float");

        var fartherCable = new PathfinderAbilities.Zipline(1, null, false,
                new Vec3(0, .95, 0), new Vec3(10, .95, 0), 0, Long.MAX_VALUE);
        var nearerCable = new PathfinderAbilities.Zipline(2, null, true,
                new Vec3(0, .2, 0), new Vec3(10, .2, 0), 0, Long.MAX_VALUE);
        var selectedCable = PathfinderAbilities.closestZipline(
                java.util.List.of(fartherCable, nearerCable), new Vec3(5, .3, 0), 1.05 * 1.05);
        if (selectedCable != nearerCable)
            throw new AssertionError("When multiple cables are in grab range, the nearest zipline must be selected");
        if (PathfinderAbilities.closestZipline(java.util.List.of(nearerCable), new Vec3(5, 2, 0), 1.05 * 1.05) != null)
            throw new AssertionError("A zipline outside grab range must not be selected");
        if (PathfinderAbilities.MAX_ACTIVE_ZIPLINES_PER_OWNER != 4
                || PathfinderAbilities.ZIPLINE_LIFETIME != Long.MAX_VALUE
                || !PathfinderAbilities.shouldDismountZipline(true, true, true)
                || PathfinderAbilities.shouldDismountZipline(true, false, true)
                || !PathfinderAbilities.shouldDismountZipline(false, false, true)
                || PathfinderAbilities.ziplineLimitReached(1)
                || PathfinderAbilities.ziplineLimitReached(2)
                || !PathfinderAbilities.ziplineLimitReached(4))
            throw new AssertionError("Zipline deployment should retain four active lines per Pathfinder without a short timer");
        if (!PathfinderAbilities.energized(100, 499) || PathfinderAbilities.energized(100, 500)
                || PathfinderAbilities.energized(100, 99))
            throw new AssertionError("Zipline glow and protection must end together exactly 20 seconds after placement");
        if (!PathfinderAbilities.ziplineDeployCue(0).equals("deploy")
                || !PathfinderAbilities.ziplineDeployCue(1).equals("expand")
                || !PathfinderAbilities.ziplineDeployCue(2).equals("cable_extension")
                || !PathfinderAbilities.ziplineDeployCue(3).equals("cable_tension")
                || PathfinderAbilities.ziplineDeployCueDurationTicks(0) <= 0
                || PathfinderAbilities.ziplineSpeedAfterInput(.7, .72, .12, 0) > .72
                || PathfinderAbilities.ziplineSpeedAfterInput(.2, .72, .12, 1) <= .32)
            throw new AssertionError("Zipline cues must be staged in source order and rider controls must respect speed caps");
        Vec3 jumpOff = PathfinderAbilities.ziplineJumpOffVelocity(new Vec3(.5, -.1, -.4));
        if (Math.abs(jumpOff.x - .5) > 1e-9 || Math.abs(jumpOff.y - .32) > 1e-9
                || Math.abs(jumpOff.z + .4) > 1e-9)
            throw new AssertionError("Jumping off a zipline must add one .42 upward impulse and preserve cable momentum");
        Vec3 cablePoint = new Vec3(4, 12, -3);
        Vec3 hangingCenter = PathfinderAbilities.ziplineRiderCenter(cablePoint);
        if (Math.abs(hangingCenter.x - cablePoint.x) > 1e-9
                || Math.abs(hangingCenter.y - (cablePoint.y - .85)) > 1e-9
                || Math.abs(hangingCenter.z - cablePoint.z) > 1e-9)
            throw new AssertionError("Zipline riders must hang below the cable instead of floating with their center on it");

        Vec3 start = new Vec3(0, 10, 0), finish = new Vec3(10, 14, 0);
        Vec3 feet = start.add(0, -1.75, 0);
        double distance = 0;
        for (int tick = 0; tick < 12; tick++) {
            var step = PathfinderAbilities.ziplineStep(start, finish, feet, 1.8, .72);
            if (step.feet().subtract(feet).length() < .7 || Math.abs(step.velocity().length() - .72) > 1e-8)
                throw new AssertionError("A mounted rider must advance along the line every tick without walking input");
            Vec3 cable = step.feet().add(0, 1.75, 0);
            Vec3 span = finish.subtract(start);
            if (cable.subtract(start).cross(span).length() > 1e-6)
                throw new AssertionError("Rider left the cable trajectory");
            distance += step.feet().distanceTo(feet);
            feet = step.feet();
        }
        if (Math.abs(distance - 8.64) > 1e-6
                || !PathfinderAbilities.ziplineStep(start, finish, finish.add(0,-1.75,0), 1.8, .72).finished()
                || !Double.isFinite(PathfinderAbilities.ziplineAimScore(new Vec3(5,10,-2), new Vec3(0,0,1), new Vec3(0,10,0), new Vec3(10,10,0)))
                || Double.isFinite(PathfinderAbilities.ziplineAimScore(new Vec3(5,10,-2), new Vec3(0,0,-1), new Vec3(0,10,0), new Vec3(10,10,0))))
            throw new AssertionError("Zipline must respect travel distance/endpoints and require aiming at the cable");

        System.out.println("PASS: hook collision and range, continuous rope pull, WASD pendulum steering, timed super-grapple, reliable release, and controlled zipline mount, travel, and audio sequence.");
    }

    private PathfinderAbilityCheck() {}
}
