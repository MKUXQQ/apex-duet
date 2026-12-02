package dev.apexduet.client;

import dev.apexduet.hero.VantageAbilities;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector3f;

final class VantageRifleMotion {
    private static final WeakHashMap<Player, Tracks> ACTORS = new WeakHashMap<>();
    private static final float DRAW = 10.25f, HOLSTER = 7.25f, ADS = 4.6f, SIDE = 4.75f;

    record Frame(float lift, float support, float swing, float settle, float sight, float side,
                 float kick, float operatingHand, float slide, float sprint, float lens) {}

    private static final class Tracks {
        final Channel rifle = new Channel(), scope = new Channel(), side = new Channel(), sprint = new Channel();
    }

    // A retarget starts at the current pose, including when another button press interrupts it.
    private static final class Channel {
        boolean seen, target;
        long observed;
        double start;
        float from, duration;

        float sample(boolean on, long stamp, double now, float in, float out) {
            if (!seen) {
                seen = true;
                target = on;
                observed = stamp;
                duration = on ? in : out;
                start = stamp >= 0 ? Math.min(now, stamp) : now;
                from = on ? 0 : stamp >= 0 ? 1 : 0;
            } else if (target != on) {
                double change = stamp >= 0 && stamp != observed ? Math.clamp((double)stamp, start, Math.max(start, now)) : now;
                from = value(change);
                target = on;
                start = change;
                duration = (on ? in : out) * Math.max(.2f, Math.abs((on ? 1 : 0) - from));
            }
            observed = stamp;
            return value(now);
        }

        private float value(double now) {
            return mix(from, target ? 1 : 0, zone(0, duration, (float)(now-start)));
        }
    }

    static Frame sample(Player p, float partial) {
        long tick = p.level().getGameTime();
        double now = tick + (double)partial;
        var mc = Minecraft.getInstance();
        boolean local = p == mc.player;
        boolean drawn = VantageAbilities.rifleDrawn(p);
        boolean scoped = local ? VantageClient.scoped() : VantageAbilities.aiming(p);
        var c = ACTORS.computeIfAbsent(p, unused -> new Tracks());
        float lift = c.rifle.sample(drawn, VantageAbilities.rifleChangedAt(p), now, DRAW, HOLSTER);
        float ads = c.scope.sample(scoped, VantageAbilities.adsChangedAt(p), now, ADS, 3.8f);
        float side = c.side.sample(VantageAbilities.canted(p), VantageAbilities.cantChangedAt(p), now, SIDE, SIDE);
        float sprint = c.sprint.sample(p.isSprinting(), -1, now, 4, 3.5f);
        float support = zone(.08f, .66f, lift);
        float sight = ads * zone(.28f, .91f, lift);
        float travel = (float)Math.sin(Math.PI * lift);
        float settle = zone(.58f,.83f,lift) * (1-zone(.83f,1,lift));
        long last = VantageAbilities.lastShot(p);
        float age = last < 0 ? 100 : (float)(tick-last)+partial;
        float handle = zone(2.6f,4.65f,age) * (1-zone(10.15f,12.65f,age)) * support;
        float slide = zone(4.6f,7f,age) * (1-zone(8f,10.2f,age));
        float opacity = drawn || lift > .001f ? zone(.53f, .96f, sight) * (1-.9f*4*side*(1-side))
                                            : zone(.1f,.88f,ads);
        return new Frame(lift,support,travel,settle,sight,side,kick(tick,last,partial)*lift,handle,slide,sprint,opacity);
    }

    static float kick(long tick, long shot, float partial) {
        if (shot < 0 || tick < shot || tick-shot >= 12) return 0;
        float t = (float)(tick-shot)+partial;
        if (t < .44f) return zone(0,.44f,t);
        float x = t-.44f;
        return (float)(Math.exp(-.57*x)*(Math.cos(.73*x)+.57/.73*Math.sin(.73*x))) * (1-zone(8,11.9f,t));
    }

    static Vector3f rear(Matrix4f rifle, Frame f, boolean reflectFittings) {
        float hand = f.operatingHand;
        // The side bar and latch wheel share their original local frame; the hand follows that fitting.
        return rifle.transformPosition(new Vector3f((reflectFittings ? -1 : 1)*.058f*hand,
                (.105f+.009f*f.slide)*hand, (.04375f+.073f*f.slide)*hand));
    }

    static Vector3f fore(Matrix4f rifle) {
        return rifle.transformPosition(new Vector3f(0, .035f, -.41f));
    }

    static float zone(float a, float b, float v) {
        float t = Math.clamp((v-a)/(b-a),0f,1f);
        return t*t*(3-2*t);
    }
    static float mix(float a,float b,float t) { return a+(b-a)*t; }
    private VantageRifleMotion() {}
}
