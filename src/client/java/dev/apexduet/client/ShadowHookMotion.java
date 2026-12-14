package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog.Action;
import org.joml.Vector3f;

import static dev.apexduet.client.Motion.*;

/** Lv2. The 30 fps reference is measured at 320 x 180, looking down -Z through the ring. */
enum ShadowHookMotion {
    IDLE(72), DRAW(20), INSPECT(82), SLASH(39), RETURN(49), RISE(42), HEAVY(52), SPIN(9), SHEATHE(10);

    private final int frames;
    ShadowHookMotion(int frames) { this.frames = frames; }
    float duration() { return frames / 30f; }

    static ShadowHookMotion action(Action action,int variant) {
        return switch (action) {
            case FIRST_DRAW, DRAW -> DRAW;
            case INSPECT -> INSPECT;
            case ATTACK -> switch (variant) {
                case 0 -> SLASH; case 1 -> RETURN; case 2 -> RISE;
                default -> throw new IllegalArgumentException("attack variant " + variant);
            };
            case HEAVY -> HEAVY;
            case SPIN -> SPIN;
            case SHEATHE -> SHEATHE;
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    static ShadowHookMotion resolve(HeirloomPoseClient.Track track) {
        return track.clip().equals("IDLE") ? IDLE : action(Action.valueOf(track.clip()),track.variant());
    }
    int variant() { return this == RETURN ? 1 : this == RISE ? 2 : 0; }
    ShadowHookMotion nextCut(float seconds) {
        // The return starts low on the left, the rise outside the right edge.
        // Once the wrist is back in view, start a fresh sweep from the catch.
        float frame = seconds * 30;
        if (this == SLASH && frame <= 17) return RETURN;
        if (this == RETURN && frame <= 24) return RISE;
        return SLASH;
    }
    String channel() {
        return switch (this) { case SLASH, RETURN, RISE -> "ATTACK"; default -> name(); };
    }

    private static Key shot(double frame,double u,double v,double depth,double angle,double pitch,double roll) {
        return k(frame,(u-160)*depth/128.53,(90-v)*depth/128.53,-depth,angle,pitch,roll);
    }
    // Keep the ring above the palm in the hand camera. Foreshortening the blade
    // toward the lens makes the hook appear to point back at the wrist.
    private static final Pose REST = shot(0,268,114,.535,-135,-27,179).pose();
    private static final Pose LEFT = shot(0,108,142,.545,0,0,-15).pose();
    private static final Pose LOW = shot(0,237,236,.55,-92,-3,167).pose();

    // The ring is fixed to the index as the fingers uncurl. Rebuild the wrist from the
    // interpolated object at every cut so a fast turn cannot detach it from the handle.
    private static Sample bind(Pose blade,Pose off,float open) {
        float grip = 1-open;
        Vector3f hand = blade.rotation().transform(new Vector3f(.088f*grip,-.024f*grip,0));
        Pose palm = new Pose(blade.x()+hand.x,blade.y()+hand.y,blade.z()+hand.z,0,0,
                -32+open*19+12*(float)Math.sin(Math.toRadians(blade.roll())));
        return new Sample(blade,palm,off,open);
    }
    record Sample(Pose blade,Pose main,Pose off,float open,float turnFrame) {
        Sample(Pose blade,Pose main,Pose off,float open) { this(blade,main,off,open,-1); }
        Sample enterFrom(Sample from,Sample start,float weight) {
            if (weight<=0) return from;
            if (weight>=1) return this;
            Pose b = blade.enterFrom(from.blade,start.blade,weight);
            // Keep the whole .32 m hook on the scene side of the lens even on interruptions.
            if (b.z()>-.427f) b = b.shift(0,0,-.427f-b.z(),0,0,0);
            return bind(b,off.enterFrom(from.off,start.off,weight),
                    Math.clamp(open+(1-weight)*(from.open-start.open),0f,1f));
        }
    }

    // 500–520. The fast first turn takes place over the raised palm.
    private static final Track EQUIP = track(
            key(0,LOW),
            shot(2,229,161,0.545,287,34,156),shot(3,226,128,0.517,286,24,179),
            shot(4,234,99,0.522,245,34,192),shot(5,235,85,0.5,178,20,178),
            shot(6,240,83,0.464,150,1,178),shot(7,239,88,0.447,118,-10,181),
            shot(8,234,95,0.444,44,2,166),shot(9,231,103,0.458,-21,-7,159),
            shot(10,236,108,.478,-87,23,177),shot(11,251,113,.51,-128,-9,172),
            shot(12,261,119,.53,-137,-24,177),shot(14,264,121,.537,-139,-27,179),
            key(20,REST));
    private static final Track RAISE_LEFT = track(
            shot(0,72,221,.56,0,0,-32),shot(5,92,142,.51,0,0,-25),key(13,LEFT));

    // 833–915. A clockwise roll, a lateral hand flip, an opposing roll and three small curls.
    private static final Track EXAMINE = track(
            key(0,REST),
            shot(1,241,128,.542,264,5,179),shot(2,221,126,0.518,234,32,186),
            shot(3,220,114,0.484,176,28,179),shot(4,217,107,0.47,122,9,172),
            shot(5,216,103,0.442,78,2,173),shot(6,216,105,0.441,25,-5,182),
            shot(7,215,102,0.47,-31,-18,185),shot(8,214,110,0.481,-85,-31,164),
            shot(9,223,111,0.489,-92,8,191),shot(10,224,112,0.491,-98,8,188),
            shot(11,225,114,0.5,-98,6,184),shot(12,224,114,0.506,-90,5,169),
            shot(13,220,104,0.468,-109,-9,141),shot(14,208,96,0.503,-98,2,121),
            shot(15,196,94,0.5,-96,27,94),shot(16,196,90,0.52,-109,59,84),
            shot(17,202,93,0.548,-161,76,63),shot(18,212,116,0.532,-239,42,28),
            shot(19,231,125,0.516,-306,21,-10),shot(20,252,139,0.51,-357,20,-12),
            shot(21,261,148,0.501,-377,0,-10),shot(22,267,150,0.499,-394,-4,-12),
            shot(23,273,148,0.48,-400,-4,-12),shot(24,276,142,0.489,-411,-6,-8),
            shot(25,274,130,0.492,-412,-4,-7),shot(26,269,111,0.503,-389,1,-5),
            shot(27,260,92,0.51,-365,8,0),shot(28,246,90,0.508,-333,14,6),
            shot(29,228,105,0.525,-264,44,47),shot(30,226,118,0.509,-225,14,40),
            shot(31,234,125,0.494,-172,4,32),shot(32,238,127,0.485,-98,7,15),
            shot(33,243,126,0.444,-70,14,0),shot(34,246,122,0.447,-3,-23,-11),
            shot(35,246,109,0.508,56,-11,0),shot(36,247,98,0.539,72,4,-102),
            shot(37,252,98,0.518,73,8,-156),shot(38,260,105,0.527,65,8,-172),
            shot(39,260,120,0.517,40,14,-178),shot(40,263,130,0.53,-6,-1,-163),
            shot(41,269,133,0.53,-47,26,-185),shot(42,270,137,0.53,-77,28,-176),
            shot(43,270,139,0.53,-77,26,-173),shot(44,267,138,0.498,-82,16,-115),
            shot(45,268,129,0.529,-51,2,-54),shot(46,271,108,0.549,-12,8,8),
            shot(47,263,111,0.55,53,7,-6),shot(48,253,111,0.568,142,-5,22),
            shot(49,244,109,0.591,209,17,14),shot(50,242,109,0.572,245,19,-5),
            shot(51,242,108,0.57,270,10,-7),shot(52,242,108,0.547,330,16,-4),
            shot(53,242,109,0.55,380,16,3),shot(54,242,109,0.561,419,18,-5),
            shot(55,243,109,0.544,494,-8,24),shot(56,244,108,0.565,536,-2,30),
            shot(57,244,103,0.558,604,18,17),shot(58,244,99,0.52,656,20,9),
            shot(59,244,98,0.523,703,12,4),shot(60,238,104,0.536,759,13,-1),
            shot(61,235,119,0.528,822,10,-10),shot(62,217,114,0.51,911,35,-39),
            shot(63,244,123,0.52,940,36,-120),shot(64,260,126,0.53,969,11,-161),
            shot(67,270,119,.528,220,-25,181),shot(72,268,115,.535,225,-27,179),key(82,REST));
    private static final Track LOOK_LEFT = track(key(0,LEFT),shot(6,101,154,.52,0,0,-8),
            shot(17,92,158,.534,0,0,-22),shot(32,96,149,.511,0,0,-26),key(60,LEFT));

    // 576–620 and 621–678. Match the wrist, not just the moving tip. Roll the
    // grip at the edge of the viewport and drive through centre in a single arc.
    private static final Pose RELEASE = shot(0,227,132,.476,58,4,156).pose();
    private static final Track ACROSS = track(key(0,REST),shot(1,335,126,.517,-145,-17,162),
            shot(2,398,137,.512,-158,0,120),shot(3,384,171,.51,-210,21,31),
            shot(4.16,326,169,.533,116,22,-13),shot(4.76,260,146,.551,111,13,-8),
            shot(5.16,197,132,.56,105,6,-6),shot(5.64,103,130,.567,94,3,-4),
            shot(6,52,138,.561,90,2,-2),shot(7,34,141,.564,93,7,5),
            shot(8,38,150,.566,95,6,4),shot(10,62,170,.569,98,2,-2),
            shot(12,68,173,.566,99,7,0),shot(13.5,62,175,.568,104,16,4),
            shot(15,52,179,.571,112,26,9),shot(16.5,50,181,.562,114,25,12),
            shot(18,153,163,.522,83,13,88),key(20,RELEASE));
    // If no third input arrives the hand stays off the right edge until the
    // flourish. The upward cut owns the early re-entry when chained instead.
    private static final Track BACK = track(key(0,ACROSS.at(15)),shot(1,42,185,.558,118,29,11),
            shot(2,33,193,.546,124,32,13),shot(3,26,200,.538,130,34,16),
            shot(4,35,196,.54,127,31,13),shot(5,100,161,.532,108,14,-8),
            shot(6,222,123,.548,72,16,-24),shot(7,338,117,.55,69,13,-10),
            shot(8,386,131,.539,86,10,15),shot(11,401,146,.53,130,6,78),
            shot(15,398,153,.537,202,-14,161),shot(22,393,164,.531,211,-17,171),
            shot(24,379,190,.521,193,-4,176),shot(26,277,197,.497,113,5,163),key(28,RELEASE));
    private static final Track UP = track(key(0,BACK.at(15)),shot(1,309,139,.53,216,-25,175),
            shot(2,273,135,.518,-132,-22,172),shot(3,254,134,.516,-123,-24,163),
            shot(4,225,126,.519,-129,-31,148),shot(5,207,114,.521,-141,-36,131),
            // Keep the same face of the hook visible through the lift and high hold (612–620).
            shot(5.5,208,76,.533,-143,-26,115),shot(6,220,19,.541,-143,-9,107),
            shot(6.5,230,9,.533,-146,-3,105),shot(7,236,7,.525,-145,-4,106),
            shot(8,241,9,.516,-145,-7,106),shot(11,249,13,.515,-147,-6,107),
            shot(14,251,15,.511,-147,-5,109),shot(16,255,23,.506,-150,-7,116),
            shot(18,269,70,.495,-176,-9,134),shot(19.5,271,107,.487,-214,-7,148),
            shot(21,252,128,.48,-264,0,156),key(23,RELEASE));
    private static final Track REACH = track(key(0,LEFT),shot(4,34,164,.482,0,0,-35),
            shot(6,-34,194,.48,0,0,-45),shot(11,-45,203,.5,0,0,-31),shot(16.5,-32,211,.52,0,0,-26),key(20,LEFT));
    private static final Track RECOVER_LEFT = track(key(0,REACH.at(15)),
            shot(5,-19,187,.536,0,0,-28),shot(7,33,148,.529,0,0,-26),
            shot(9,90,155,.535,0,0,-21),shot(15,90,159,.54,0,0,-17),
            shot(24,88,158,.54,0,0,-18),key(33,LEFT));
    private static final Track DESCEND_LEFT = track(key(0,RECOVER_LEFT.at(15)),shot(1.5,107,142,.539,0,0,-17),shot(3,81,150,.52,0,0,-24),
            shot(5,-19,187,.521,0,0,-28),shot(11,-30,202,.511,0,0,-36),key(22,LEFT));

    // The last light hit in the recording (664–678) returns with a single ring flourish.
    private static final Track CATCH = track(key(0,RELEASE),shot(3,224,128,.47,46,1,170),
            shot(5,230,123,.473,18,-8,175),shot(6,236,112,.474,-29,-4,177),
            shot(7,240,100,.47,-92,14,180),shot(8,242,92,.462,-159,14,181),
            shot(9,241,93,.45,-224,6,184),shot(10,240,96,.455,-281,6,186),
            shot(11,238,100,.464,-346,1,188),shot(12,240,111,.467,-415,-4,176),
            shot(13,254,117,.504,-486,-20,173),shot(15,269,119,.533,-499,-28,179),key(19,REST));

    // 700–752. Sweep over the palm, then drive the point away from the camera.
    // At full extension the tip passes left of the crystal and almost disappears in perspective.
    private static final Track POWER = track(key(0,REST),shot(1,282,121,.51,-144,-22,169),
            shot(2,317,113,.499,-160,-8,145),shot(2.5,296,91,.479,-193,0,100),
            shot(3,254,70,.474,135,5,57),shot(3.5,205,98,.50,112,14,42),
            shot(4,170,138,.54,99,23,29),shot(4.55,163,144,.566,96,30,17),
            shot(5,170,141,.591,94,36,4),shot(6,182,133,.612,93,45,-12),
            shot(8,189,127,.623,95,51,-21),shot(11,185,130,.62,96,48,-24),
            shot(12,181,135,.613,94,43,-26),shot(13,172,149,.599,90,34,-40),
            shot(14,150,170,.569,74,24,-57),shot(15,112,180,.54,35,15,-82),
            shot(15.5,99,167,.517,4,8,-99),shot(16,94,148,.493,-35,0,-115),
            shot(17,96,120,.467,-96,-10,-143),shot(18,93,114,.44,-122,-14,-160),
            shot(21,66,122,.442,-114,-3,186),shot(24,56,131,.445,-98,14,164),
            shot(26,62,136,.481,-97,5,154),shot(28,99,132,.48,-113,0,174),
            shot(29,133,119,.465,203,-2,189),shot(30,180,113,.433,176,0,173),
            shot(31,218,99,.429,138,3,191),shot(32,242,104,.429,106,0,174),
            shot(33,269,115,.427,96,-18,187),shot(34,277,121,.463,79,-28,199),
            shot(35,281,131,.489,31,2,157),shot(36,277,134,.457,-30,0,178),
            shot(37,265,134,.487,-69,-4,188),shot(38,258,128,.516,-121,-24,173),
            shot(40,264,117,.534,-138,-28,178),shot(44,268,114,.535,-135,-27,179),key(52,REST));
    private static final Track BRACE = track(key(0,LEFT),shot(3,18,183,.52,0,0,-36),
            shot(6,-32,211,.52,0,0,-41),shot(13,-39,211,.52,0,0,-44),
            shot(41,-39,211,.52,0,0,-39),shot(44,3,172,.52,0,0,-31),
            shot(46,58,148,.52,0,0,-23),key(50,LEFT));
    private static final Track LOWER = track(key(0,REST),shot(3,270,123,.5,-128,-24,156),key(10,LOW));

    // The loop ends at 201 degrees, exactly one revolution from CATCH frame 8.
    // Continue in the same direction, easing up to the recorded catch speed.
    static Sample finishSpin(Sample from,float seconds) {
        float f = seconds * 30;
        if (f >= 12) return IDLE.sample(seconds - 12/30f);
        float t = 8 + f - (f < 4 ? f*(.5f-.0625f*f) : 1);
        Sample catchPose = bind(CATCH.at(t),LEFT,smooth((15-t)/3));
        if (f >= 3) return catchPose;
        return catchPose.enterFrom(from,bind(CATCH.at(8),LEFT,1),smooth(f/3));
    }

    Sample sample(float seconds) {
        float f = Math.max(0,seconds*30);
        f = this == SPIN || this == IDLE ? f % frames : Math.min(f,frames);
        return switch (this) {
            case IDLE -> {
                float pulse = (float)(1-Math.cos(2*Math.PI*f/frames));
                yield bind(REST.shift(.0015f*pulse,.003f*pulse,0,.45f*pulse,0,0),
                        LEFT.shift(-.001f*pulse,.002f*pulse,0,0,0,0),0);
            }
            case DRAW -> bind(EQUIP.at(f),RAISE_LEFT.at(f),smooth((11.5f-f)/2));
            case INSPECT -> bind(EXAMINE.at(f),LOOK_LEFT.at(f),smooth(f/2)*smooth((65-f)/3));
            case SLASH,RETURN,RISE -> {
                int release = this == SLASH ? 20 : this == RETURN ? 28 : 23;
                float t = f-release;
                Track swing = this == SLASH ? ACROSS : this == RETURN ? BACK : UP;
                Pose off = this == SLASH ? REACH.at(f) : this == RETURN ? RECOVER_LEFT.at(f) : DESCEND_LEFT.at(f);
                yield bind(t < 0 ? swing.at(f) : CATCH.at(t),off,
                        smooth((t-2)/3)*smooth((15-t)/3));
            }
            case HEAVY -> bind(POWER.at(f),BRACE.at(f),smooth((f-26)/4)*smooth((39-f)/2));
            case SPIN -> {
                float a = (float)(Math.PI*2*f/frames);
                float s = (float)Math.sin(a), c = (float)Math.cos(a);
                Pose ring = new Pose(.222f+.01f*s,-.076f-.016f*c,-.477f+.009f*s,
                        201-40*f+8*s,-9-8*c,176-6*s);
                Sample turn = bind(ring,LEFT,1);
                yield new Sample(ring,turn.main,LEFT,1,f);
            }
            case SHEATHE -> bind(LOWER.at(f),Pose.mix(LEFT,RAISE_LEFT.at(0),smooth(f/frames)),0);
        };
    }
}
