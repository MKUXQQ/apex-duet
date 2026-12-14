package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog.Action;
import static dev.apexduet.client.Motion.Pose;
import static dev.apexduet.client.Motion.k;
import static dev.apexduet.client.Motion.key;
import static dev.apexduet.client.Motion.track;

/** Camera-space curves fitted to the supplied final-variant footage. Local +X is the unscaled prop axis, origin at the pivot. */
enum PrismMotion {
    IDLE(60), DRAW(34), INSPECT(121), SHOWCASE(87), ROLL(36), SPIN(9), SWEEP(21), RETURN(22), HEAVY(48), SHEATHE(9), CATCH(18);

    private static final PrismMotion[] INSPECTIONS = { INSPECT, SHOWCASE, ROLL };
    private final int frames;
    PrismMotion(int frames) { this.frames = frames; }
    float duration() { return frames / 30f; }
    int variant() { return switch (this) { case RETURN, SHOWCASE -> 1; case ROLL -> 2; default -> 0; }; }
    String channel() {
        return switch (this) {
            case SWEEP, RETURN -> "ATTACK";
            case SHOWCASE, ROLL -> "INSPECT";
            default -> name();
        };
    }
    static int inspectionCount() { return INSPECTIONS.length; }
    static PrismMotion action(Action action, int variant) {
        return switch (action) {
            case FIRST_DRAW, DRAW -> DRAW;
            case INSPECT -> INSPECTIONS[variant];
            case SPIN -> SPIN;
            case ATTACK -> variant == 0 ? SWEEP : RETURN;
            case HEAVY -> HEAVY;
            case SHEATHE -> SHEATHE;
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    static PrismMotion resolve(HeirloomPoseClient.Track track) {
        return switch (track.clip()) {
            case "ATTACK", "INSPECT" -> action(Action.valueOf(track.clip()), track.variant());
            default -> valueOf(track.clip());
        };
    }

    record Sample(Pose pivot, Pose main, Pose off, float open, float rest) {
        Sample resting(float amount) { return new Sample(pivot,main,off,open,amount); }
        // FirstPerson.arm puts the end of the bare hand at +1.2 * .88 / 16. Place
        // the grip inside that block; only the spinning ring rides on its front edge.
        ArmFrame arm(boolean mirror) {
            // Swing the elbow out for the rotation. At rest keep the handle on
            // the near side of the palm so the pommel extends past the grip.
            var basis=ArmFrame.at(main.shift((-.25f-main.x())*open+(.074f-main.x())*rest,
                    (-.08f-main.y())*open+(-.39f-main.y())*rest,
                    (.096f-main.z())*open+(-.208f-main.z())*rest,0,0,0),true,mirror);
            float side=mirror ? -1 : 1;
            var anchor=basis.point(side*(.029f-.009f*open+.005f*rest),.039f+.035f*open+.009f*rest,
                    -.029f-.056f*open-.045f*rest);
            return new ArmFrame(basis.x()+side*main.x()-anchor.x, basis.y()+main.y()-anchor.y,
                    basis.z()+main.z()-anchor.z, basis.xx(),basis.xy(),basis.xz(),
                    basis.yx(),basis.yy(),basis.yz(),basis.zx(),basis.zy(),basis.zz());
        }
    }
    // Coordinates are marked on 480x270 frames. Recover a 3D pivot at the fitted depth for the
    // hand projection. Motion.Track unwraps successive angles and matches velocity through keys.
    private static Motion.Key ring(double frame, double x, double y, double depth,
                                   double turn, double tilt, double roll) {
        return k(frame, (x - 240) * depth / 192.8, (135 - y) * depth / 192.8, -depth, turn, tilt, roll);
    }
    private static Motion.Key palm(double frame, double dx, double dy, double dz, double roll) {
        return k(frame, dx, dy, dz, 0, 0, roll);
    }
    // Keep the projected upper-left blade direction from 1577. The hand position
    // comes from the player's cropped still, aligned using the unchanged left arm.
    private static final Pose REST = ring(0,230,195,.484,162,25,-21).pose();
    private static final Pose JOIN = new Pose(-.009f,-.150f,-.57f,161,1,-27);
    private static final Pose NEAR = new Pose(-.116f,-.277f,-.56f,0,0,-19);
    private static final Pose LEFT = new Pose(-.305f,-.309f,-.58f,0,0,-28);
    private static final Pose DOWN = new Pose(-.367f,-.541f,-.562f,0,0,-7);
    private static final Pose HIDDEN = new Pose(.581f,-.507f,-.525f,-27,-10,-28);
    // Animate the point of contact along the local handle, so a cut between poses
    // still rotates the hand about that same point on the interpolated mesh.
    static Sample held(Pose pivot, float open, float roll, Pose off) {
        var socket=pivot.rotation().transform(new org.joml.Vector3f(-.089f*(1-open),0,0));
        var main=new Pose(pivot.x()+socket.x,pivot.y()+socket.y,pivot.z()+socket.z,0,0,roll);
        return new Sample(pivot,main,off,open,0);
    }
    private static Sample held(Pose pivot, Pose hand, Pose off) {
        return held(pivot,hand.x(),hand.roll(),off);
    }
    private static Motion.Key grip(double frame,double open,double roll) {
        return k(frame,open,0,0,0,0,roll);
    }
    private static final Motion.Track SETTLE = track(key(0,JOIN), ring(2,238,185,.561,160,7,-29),
            ring(6,251,190,.504,156,26,-29),ring(8,243,196,.491,157,29,-25),key(10,REST));
    private static final Motion.Track SETTLE_OFF = track(key(0,NEAR),palm(4,-.172,-.249,-.561,-5),key(10,LEFT));
    private static Sample settle(float frame) {
        return held(SETTLE.at(frame),0,-27,SETTLE_OFF.at(frame)).resting(Motion.smooth(frame/10));
    }

    // Take 1528–1552. The first turn travels left across an open palm. The short, edge-on
    // second turn is mostly a wrist roll. The supporting hand arrives after the first apex.
    private static final Motion.Track DRAW_RING = track(key(0,HIDDEN),
            ring(1,481,241,.426,-17,-8,-25), ring(2,438,189,.407,19,-3,-21),
            ring(3,409,163,.405,59,3,-14), ring(4,384,144,.461,137,37,15),
            ring(5,347,143,.549,207,8,22), ring(6,333,147,.601,262,-3,7),
            ring(7,315,155,.588,311,-3,-11), ring(8,299,159,.536,343,-2,-23),
            ring(9,286,164,.477,367,-2,-32), ring(10,278,172,.46,387,1,-41),
            ring(11,269,184,.473,415,7,-49), ring(12,263,204,.505,459,44,-35),
            ring(13,278,222,.54,559,57,39), ring(14,305,230,.52,652,13,122),
            ring(15,304,207,.496,717,-2,151), ring(16,279,187,.508,747,7,170),
            ring(17,245,179,.534,781,64,208), ring(18,230,187,.563,866,24,284),
            ring(19,230,191,.568,881,5,318), ring(20,232,190,.57,883,2,329), key(24,JOIN));
    private static final Motion.Track DRAW_PALM = track(grip(0,.84,-27),grip(2,1,-20),grip(4,1,-7),
            grip(8,1,19),grip(11,1,10),grip(13,1,30),grip(16,1,27),grip(18,.09,-5),grip(22,0,-27));
    private static final Motion.Track DRAW_OFF = track(key(0,DOWN), key(10,DOWN),
            palm(12,-.282,-.397,-.525,-2), palm(14,-.181,-.281,-.524,10),
            palm(17,-.108,-.247,-.535,27), palm(20,-.092,-.258,-.541,-7), key(24,NEAR));

    // The ring is nearly stationary while the near and far halves of the arc have very
    // different apparent lengths. Frames 910–933, resampled to the nine-frame input loop.
    // The keys on either side of the period retain both tangents through the seam.
    private static Motion.Key before(double f) { return ring(f,343,155,.51,251,1,28); }
    private static Motion.Key seam(double f) { return ring(f,344,157,.525,271,-7,24); }
    private static Motion.Key after(double f) { return ring(f,344,157,.54,319,-9,12); }
    private static final Motion.Track TURN = track(before(-1),seam(0),after(1),
            ring(2,344,157,.531,373,-5,-11), ring(3,344,157,.507,411,-3,-27),
            ring(4,344,153,.495,432,15,-35),ring(5,343,150,.515,454,57,-35),
            ring(5.5,342,149,.522,488,72,-18), ring(6,342,149,.524,553,71,16),
            ring(6.5,343,149,.518,589,54,30), ring(7,343,152,.505,600,38,35),
            before(8),seam(9),after(10));
    private static Sample turn(float frame) {
        return held(TURN.at(frame%9),1,-51,DOWN);
    }

    // From 891–898 the wrist dips, turns palm up, then rises into the free spin.
    private static final Motion.Track LOOK_IN = track(key(0,REST),ring(.9,258,211,.502,159,19,-44),
            ring(1.54,290,217,.511,184,48,-40), ring(2.18,321,201,.516,226,45,-3),
            before(3),seam(4),after(5));
    private static final Motion.Track QUICK_IN = track(key(0,REST),ring(.63,255,204,.497,179,32,-29),
            ring(1.02,282,192,.507,225,54,9), ring(1.57,319,164,.522,280,29,33),
            ring(2.5,344,157,.534,366,-5,-8),ring(3,344,157,.507,411,-3,-27),
            ring(4,344,153,.495,432,15,-35),ring(5,343,150,.515,454,57,-35));
    private static final Motion.Track OPEN_PALM = track(grip(0,0,-27),grip(1.3,.63,-12),
            grip(2.5,1,-36),grip(3.85,1,-51));
    private static final Motion.Track OPEN_OFF = track(key(0,LEFT),palm(1,-.288,-.294,-.555,-15),
            palm(2.2,-.314,-.354,-.55,8),key(3.96,DOWN));
    private static Sample opening(Motion.Track ring,float frame) {
        var hand=OPEN_PALM.at(frame);
        return held(ring.at(frame),hand,OPEN_OFF.at(frame)).resting(1-hand.x());
    }
    static Sample spinEntry(float seconds) {
        float f=Math.max(0,seconds*30);
        return f<4 ? opening(QUICK_IN,f) : turn(f);
    }

    // The last turn (1931–1938) drifts towards the centre. The off hand reaches the
    // returning grip two frames after the palm starts closing, then settles independently.
    private static final Motion.Track CLOSE_RING = track(before(-1),seam(0),after(1),
            ring(2,331,178,.502,359,-6,-5), ring(3,298,181,.488,401,-4,-28),
            ring(4,261,185,.538,455,31,25), ring(5,241,187,.55,507,26,11),
            ring(6,232,190,.568,521,1,-19), key(8,JOIN));
    private static final Motion.Track CLOSE_PALM = track(grip(0,1,-51),grip(2,1,-38),
            grip(3,1,-27),grip(4,.86,6),grip(6,.10,-12),grip(8,0,-27));
    private static final Motion.Track CLOSE_OFF = track(key(0,DOWN),palm(2,-.308,-.397,-.525,1),
            palm(4,-.191,-.311,-.55,8),palm(6.5,-.095,-.251,-.54,11),key(8,NEAR));
    private static Sample close(float frame) {
        return frame<8 ? held(CLOSE_RING.at(frame),CLOSE_PALM.at(frame),CLOSE_OFF.at(frame)) : settle(frame-8);
    }

    // The earlier, unlit take (159-246) shows both faces and the thin edge before
    // the hand returns. Keep the open-hand pause and the two much shorter wrist rolls.
    private static final Motion.Track SHOW_RING = track(key(0,REST),
            ring(3,299,199,.524,147,25,-58),ring(4,329,183,.529,132,18,-94),
            ring(6,357,172,.522,106,18,-139),ring(9,351,176,.521,88,42,-181),
            ring(14,350,177,.523,87,44,-189),ring(24,353,174,.517,86,43,-185),
            ring(32,355,176,.520,87,44,-180),ring(34,356,177,.521,90,40,-171),
            ring(36,345,186,.528,103,20,-136),ring(38,331,192,.528,132,16,-85),
            ring(40,329,194,.531,157,9,-41),ring(43,333,190,.525,174,3,8),
            ring(49,334,188,.522,175,2,13),ring(52,329,189,.527,174,4,8),
            ring(55,322,193,.532,162,12,-29),ring(58,327,203,.544,145,26,-78),
            ring(61,337,201,.556,129,17,-115),ring(65,342,198,.556,121,11,-128),
            ring(72,341,197,.558,122,12,-125),ring(76,340,199,.564,127,19,-117),
            ring(80,318,206,.551,149,29,-75),ring(84,267,209,.509,158,30,-39),key(87,REST));
    private static final Motion.Track SHOW_HAND = track(grip(0,0,-27),grip(4,.11,1),grip(9,1,53),
            grip(24,1,47),grip(33,1,49),grip(38,.13,1),grip(43,0,-46),grip(50,0,-50),
            grip(58,.11,-1),grip(65,.06,26),grip(74,.05,23),grip(81,0,-2),grip(87,0,-27));
    private static final Motion.Track SHOW_OFF = track(key(0,LEFT),palm(3,-.314,-.352,-.567,-14),
            key(8,DOWN),key(77,DOWN),palm(83,-.34,-.365,-.56,-12),key(87,LEFT));

    // Adapt the short outward reach and back-of-hand roll from 1920-1938. The last
    // keys match the phase and velocity of the catch, which travels back to centre.
    private static final Motion.Track ROLL_RING = track(key(0,REST),
            ring(3,336,213,.554,162,42,-21),ring(5,411,220,.581,156,40,-5),
            ring(7,433,192,.576,137,34,27),ring(9,428,157,.558,142,61,67),
            ring(10,417,158,.543,143,79,68),ring(11,401,163,.531,61,55,2),
            ring(12,382,174,.524,39,9,-11),ring(13,372,181,.523,69,2,-14),
            ring(14,363,182,.527,116,10,-21),ring(15,356,176,.532,176,33,2),
            ring(16,349,162,.522,225,27,23),before(17),seam(18),after(19));
    private static final Motion.Track ROLL_HAND = track(grip(0,0,-27),grip(5,0,-12),grip(9,.22,14),
            grip(11,1,46),grip(15,1,7),grip(18,1,-51));
    private static final Motion.Track ROLL_OFF = track(key(0,LEFT),palm(5,-.302,-.321,-.575,-22),
            palm(12,-.332,-.384,-.548,-11),key(18,DOWN));

    // 1624–1638 and 1640–1654. The two accents pass through the reticle from different
    // directions. Keep the ring to its right on the first reach and below on the second.
    private static final Motion.Track REACH = track(key(0,REST),ring(1,295,206,.506,165,19,-31),
            ring(2.55,437,230,.544,173,1,-10),ring(4,510,217,.514,175,0,23),
            ring(5,483,166,.538,178,9,44),ring(6,371,157,.646,177,43,59),
            ring(7,284,156,.697,156,36,47),ring(8,311,176,.592,147,23,26),
            ring(9,349,195,.545,153,41,-1),ring(10.5,360,201,.54,155,50,-15),
            ring(13,354,198,.548,155,48,-19),ring(15.5,343,191,.562,150,32,-29),
            ring(18,295,193,.525,156,30,-31),key(21,REST));
    private static final Motion.Track RISE = track(key(0,REST),ring(1.45,275,207,.526,140,27,-17),
            ring(2.25,302,239,.546,121,34,3),ring(3.5,228,329,.521,98,5,23),
            ring(5,163,310,.528,78,0,29),ring(6,151,280,.55,67,-4,38),
            ring(7,161,237,.621,59,3,42),ring(8,227,160,.776,62,50,32),
            ring(9,216,173,.687,58,54,16),ring(11,202,192,.562,58,63,-5),
            ring(14,209,191,.562,58,62,-11),ring(16,216,188,.565,65,56,-17),
            ring(18,265,181,.568,109,31,-34),ring(20,259,192,.521,152,30,-35),key(22,REST));
    private static final Motion.Track REACH_HAND = track(grip(0,0,-27),grip(4,0,31),
            grip(7,0,48),grip(10,0,-5),grip(19,0,-27));
    private static final Motion.Track RISE_HAND = track(grip(0,0,-27),grip(4,0,15),
            grip(8,0,41),grip(12,0,9),grip(21,0,-27));
    private static final Motion.Track REACH_OFF = track(key(0,LEFT),palm(3,-.253,-.193,-.544,-8),
            palm(5,-.229,-.173,-.51,9),palm(7,-.351,-.31,-.542,4),
            palm(11,-.317,-.268,-.562,12),palm(15,-.231,-.225,-.54,1),key(21,LEFT));
    private static final Motion.Track RISE_OFF = track(key(0,LEFT),palm(3,-.18,-.203,-.56,7),
            palm(5,-.245,-.211,-.54,16),palm(8,-.404,-.271,-.506,29),
            palm(13,-.332,-.247,-.541,18),palm(17,-.254,-.263,-.562,8),key(22,LEFT));
    // Final take 1952–1999, repeated at 2000. Both hands meet on frame 8. The
    // second half follows the moving ring through a low loop and an overhead catch.
    private static final Motion.Track HEAVY_RING = track(key(0,REST),
            ring(1,342,246,.411,154,4,-32),ring(3,461,289,.46,157,30,-38),
            ring(4.8,510,293,.46,155,36,-36),ring(5.6,479,280,.486,151,43,-26),
            ring(6.5,314,187,.625,147,50,-6),ring(7,264,155,.67,147,51,7),
            ring(8,260,154,.68,144,45,12),ring(9,273,161,.687,143,43,14),
            ring(11,277,163,.675,140,57,13),ring(13,280,164,.65,145,58,10),
            ring(15,277,165,.625,136,58,8),ring(16,278,166,.61,113,73,3),
            ring(17,284,168,.586,28,82,-64),ring(19,310,169,.56,17,57,-98),
            ring(21,264,173,.54,14,45,-128),ring(23,164,183,.52,94,66,-150),
            ring(24,156,209,.514,137,43,-147),ring(25,186,229,.532,161,27,-140),
            ring(26,249,250,.541,202,15,-155),ring(27,329,245,.54,233,21,-164),
            ring(28,371,218,.538,259,15,-163),ring(29,377,180,.54,286,8,-165),
            ring(31,361,165,.53,361,6,-168),ring(32,321,154,.528,406,15,-154),
            ring(33,274,169,.54,450,41,-126),ring(34,242,173,.558,496,38,-68),
            ring(35,225,178,.547,520,13,-40),ring(37,229,187,.56,525,9,-29),
            key(40,JOIN),key(48,REST));
    private static final Motion.Track HEAVY_HAND = track(grip(0,0,-27),grip(4,0,-39),
            grip(7,0,19),grip(13,0,12),grip(17,0,1),grip(21,.06,-33),grip(23,.51,-48),
            grip(25,.78,-13),grip(27,1,28),grip(30,1,40),grip(33,.87,18),grip(35,.08,-11),grip(38,0,-27));
    private static final Motion.Track HEAVY_OFF = track(key(0,LEFT),palm(2,-.09,-.456,-.54,-18),
            palm(5,.067,-.448,-.51,1),palm(7,.093,-.158,-.47,29),palm(9,.101,-.177,-.48,27),
            palm(15,.098,-.187,-.475,24),palm(17,.064,-.356,-.502,11),key(20,DOWN),
            key(29,DOWN),palm(31,-.275,-.319,-.55,12),palm(33,-.154,-.216,-.536,26),
            palm(35,-.093,-.222,-.531,14),key(38,NEAR),key(41,NEAR),key(48,LEFT));
    private static final Motion.Track STOW = track(key(0,REST),ring(2,286,185,.51,147,22,-19),
            ring(5,359,213,.536,99,47,5),ring(7,399,272,.512,14,30,1),key(9,HIDDEN));
    private static final Motion.Track STOW_OFF = track(key(0,LEFT),palm(3,-.272,-.321,-.555,-15),key(8,DOWN));

    Sample at(float seconds) {
        float frame = Math.max(0,seconds*30);
        return switch(this) {
            case IDLE -> {
                double phase = (frame % frames)*2*Math.PI/frames;
                float up=.006f*(float)Math.sin(phase), side=.004f*(float)(Math.cos(phase)-1);
                yield held(REST.shift(side,up,0,up*130,0,0),0,-27,LEFT.shift(side,up,0,0,0,0)).resting(1);
            }
            case DRAW -> frame<24 ? held(DRAW_RING.at(frame),DRAW_PALM.at(frame),DRAW_OFF.at(frame)) : settle(frame-24);
            case INSPECT -> {
                if(frame<4) yield opening(LOOK_IN,frame);
                yield frame<103 ? turn(frame-4) : close(frame-103);
            }
            case SHOWCASE -> held(SHOW_RING.at(frame),SHOW_HAND.at(frame),SHOW_OFF.at(frame)).resting(restBlend(frame,5));
            case ROLL -> frame<18 ? held(ROLL_RING.at(frame),ROLL_HAND.at(frame),ROLL_OFF.at(frame)).resting(restBlend(frame,5)) : close(frame-18);
            case SPIN -> turn(frame);
            case CATCH -> close(frame);
            case SHEATHE -> held(STOW.at(frame),0,-27,STOW_OFF.at(frame)).resting(1-Motion.smooth(frame/4));
            case SWEEP -> held(REACH.at(frame),REACH_HAND.at(frame),REACH_OFF.at(frame)).resting(restBlend(frame,4));
            case RETURN -> held(RISE.at(frame),RISE_HAND.at(frame),RISE_OFF.at(frame)).resting(restBlend(frame,4));
            case HEAVY -> held(HEAVY_RING.at(frame),HEAVY_HAND.at(frame),HEAVY_OFF.at(frame)).resting(restBlend(frame,6));
        };
    }
    private float restBlend(float frame,float fade) {
        return 1-Motion.smooth(Math.min(frame,frames-frame)/fade);
    }
}
