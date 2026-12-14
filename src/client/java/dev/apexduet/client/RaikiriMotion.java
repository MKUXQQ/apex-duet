package dev.apexduet.client;

import dev.apexduet.hero.HeroActionCatalog.Action;
import org.joml.Vector3f;

import static dev.apexduet.client.Motion.*;

/** Frame numbers refer to the supplied 30 Hz purple variant, measured on a 320 x 180 image. */
enum RaikiriMotion {
    IDLE(72), DRAW(36), INSPECT(135), SLASH(78), RETURN(81), DIAGONAL(70), HEAVY(74), SPIN(15), SHEATHE(12);

    private final int frames;
    RaikiriMotion(int frames) { this.frames = frames; }
    float duration() { return frames / 30f; }

    static RaikiriMotion action(Action action,int variant) {
        return switch (action) {
            case FIRST_DRAW, DRAW -> DRAW;
            case INSPECT -> INSPECT;
            case ATTACK -> switch (variant) {
                case 0 -> SLASH; case 1 -> RETURN; case 2 -> DIAGONAL;
                default -> throw new IllegalArgumentException("attack variant " + variant);
            };
            case HEAVY -> HEAVY;
            case SPIN -> SPIN;
            case SHEATHE -> SHEATHE;
            default -> throw new IllegalArgumentException(action.id());
        };
    }
    static RaikiriMotion resolve(HeirloomPoseClient.Track track) {
        return track.clip().equals("IDLE") ? IDLE : action(Action.valueOf(track.clip()),track.variant());
    }
    int variant() { return this == RETURN ? 1 : this == DIAGONAL ? 2 : 0; }
    // The second and third cuts begin at the preceding stop. Once the hands
    // have started putting the blade away, draw a fresh cut from that pose.
    RaikiriMotion nextCut(float time) {
        if (time*30 > 20) return SLASH;
        return this == SLASH ? RETURN : this == RETURN ? DIAGONAL : SLASH;
    }
    String channel() {
        return switch (this) { case SLASH, RETURN, DIAGONAL -> "ATTACK"; default -> name(); };
    }

    // The camera looks down -Z. The origin of both parts is the centre of the guard.
    private static Key shot(double frame,double u,double v,double depth,double angle,double pitch,double roll) {
        return k(frame,(u-160)*depth/128.53,(90-v)*depth/128.53,-depth,angle,pitch,roll);
    }

    private static final Pose REST = shot(0,269,155,.487,-34,-10,176).pose();
    private static final Pose AWAY = new Pose(.46f,-.79f,-.56f,-58,6,175);
    private static final Pose LOW = new Pose(.11f,-.83f,-.57f,-15,0,180);
    private static final Pose HIDDEN_HAND = new Pose(-.28f,-.75f,-.49f,0,0,-20);

    private static Pose socket(Pose pose,float x,float y,float z,float roll) {
        Vector3f p = pose.rotation().transform(new Vector3f(x,y,z));
        return new Pose(pose.x()+p.x,pose.y()+p.y,pose.z()+p.z,0,0,roll);
    }
    private static Pose grip(Pose blade) { return socket(blade,-.105f,0,0,-26); }
    private static Pose support(Pose sheath) { return socket(sheath,.16f,.004f,0,19); }

    // The scabbard follows the tangent of the curved blade as the blade slides out.
    // At zero travel the very same transform is shared, including while blending into a cut.
    private static Pose slide(Pose blade,float distance) {
        if (distance <= 0) return blade;
        float slope = .16f*distance/(.94f*.94f);
        Pose p = socket(blade,distance,.5f*distance*slope,0,0);
        var angles = blade.rotation().rotateZ((float)Math.atan(slope)).getEulerAnglesZYX(new Vector3f())
                .mul(180f/(float)Math.PI);
        return new Pose(p.x(),p.y(),p.z(),angles.z,angles.y,angles.x);
    }

    // During the fast push home, travel is driven by the guard, not a second
    // easing clock. Otherwise the mouth retreats and then jumps forward again.
    private static Pose close(Pose blade,Pose start,Pose finish,float travel) {
        return slide(blade,travel*Math.clamp((finish.x()-blade.x())/(finish.x()-start.x()),0f,1f));
    }

    // A cut can interpolate from any roll to any other roll. Keep both ends on the
    // scene side of the near plane while the interpolated axis passes through the camera.
    private static Pose clearLens(Pose pose) {
        var q = pose.rotation();
        float tip = q.transform(new Vector3f(.94f,.08f,0)).z;
        float pommel = q.transform(new Vector3f(-.31f,0,0)).z;
        float limit = -.14f-Math.max(0,Math.max(tip,pommel));
        return pose.z() <= limit ? pose : pose.shift(0,0,limit-pose.z(),0,0,0);
    }

    record Sample(Pose blade,Pose sheath,Pose main,Pose off,boolean turning) {
        Sample(Pose blade,Pose sheath,Pose main,Pose off) { this(blade,sheath,main,off,false); }
        // With an occupied offhand there is no second palm to catch the toss or carry a loose sheath.
        Pose mainWrist(boolean free) { return free ? main : grip(blade); }
        boolean hasSheath(boolean free) { return free || blade == sheath; }

        Sample enterFrom(Sample from,Sample start,float weight) {
            if (weight <= 0) return from;
            if (weight >= 1) return this;
            Pose b = clearLens(blade.enterFrom(from.blade,start.blade,weight));
            Pose s = blade == sheath && from.blade == from.sheath ? b :
                    clearLens(sheath.enterFrom(from.sheath,start.sheath,weight));
            // Carry the left hand with the grip, preserving its changing offset when it opens.
            Pose g = grip(b), a = grip(from.blade), z = grip(blade);
            Pose l = Pose.mix(from.off.shift(-a.x(),-a.y(),-a.z(),0,0,0),
                    off.shift(-z.x(),-z.y(),-z.z(),0,0,0),weight);
            Pose r = from.main.equals(support(from.sheath)) && main.equals(support(sheath)) ? support(s)
                    : main.enterFrom(from.main,start.main,weight);
            return new Sample(b,s,r,l.shift(g.x(),g.y(),g.z(),0,0,0),turning);
        }
    }

    private static Sample held(Pose blade,Pose sheath) {
        return new Sample(blade,sheath,support(sheath),grip(blade));
    }
    private static Pose palm(Pose blade) { return grip(blade).shift(-.009f,.037f,.029f,0,0,18); }
    private static Sample idle(float f) {
        double phase = 2*Math.PI*f/IDLE.frames;
        float x = (float)Math.cos(phase)-1, y = (float)Math.sin(phase);
        Pose p = REST.shift(.0014f*x,.0022f*y,.0012f*x,.34f*y,.2f*x,.44f*y);
        return new Sample(p,p,support(p),palm(p));
    }

    // 38–74. A free turn over the open palm, a catch at 52 and a separate sweep of
    // the left hand past the newly closed guard. The sheath enters from the right.
    private static final Track EQUIP = track(
            shot(0,121,166,.61,1,70,95),shot(1,108,152,.60,7,66,108),
            shot(2,98,131,.56,21,62,134),shot(3,88,121,.51,36,63,148),
            shot(4,65,68,.402,129,40,153),shot(5,42,60,.35,139,31,172),
            shot(6,34,59,.334,147,27,181),shot(7,18,67,.343,162,22,186),
            shot(8,2,93,.348,201,18,181),shot(9,12,116,.355,226,22,182),
            shot(10,29,112,.463,263,20,201),shot(11,40,109,.49,300,10,191),
            shot(12,45,107,.50,316,12,185),shot(13,55,105,.52,337,15,182),
            shot(14,58,111,.54,353,15,177),shot(15,57,113,.55,355,14,173),
            shot(16,58,115,.55,356,14,170),shot(17,77,120,.53,355,10,171),
            shot(18,208,133,.405,348,4,176),shot(19,198,132,.40,347,2,179),
            shot(21,189,135,.405,348,2,180),shot(24,191,136,.407,348,2,180),
            shot(27,203,139,.419,344,0,177),shot(29,240,161,.451,329,-6,175),
            shot(31,265,162,.48,326,-9,176),key(36,REST));
    private static final Track OPEN_HAND = track(
            shot(2,67,146,.5,0,0,-28),shot(4,61,106,.50,0,0,-38),
            shot(6,53,90,.46,0,0,-47),shot(8,38,87,.42,0,0,-24),
            shot(10,29,90,.425,0,0,13),shot(12,29,101,.46,0,0,28),
            shot(14,32,108,.50,0,0,18));
    private static final Track REACH = track(
            key(17,grip(EQUIP.at(17))),shot(18,238,113,.325,0,0,22),
            shot(20,284,102,.354,0,0,26),shot(24,281,106,.353,0,0,19),
            shot(27,275,128,.372,0,0,12),shot(30,237,157,.416,0,0,4),
            key(36,palm(REST)));
    private static Sample draw(float f) {
        Pose b = EQUIP.at(f);
        Pose s = f <= 12 ? AWAY : f < 16 ? Pose.mixShortest(AWAY,slide(EQUIP.at(16),.86f),smooth((f-12)/4))
                : f < 18 ? close(b,EQUIP.at(16),EQUIP.at(18),.86f) : b;
        Pose l = f < 17 ? Pose.mix(grip(b),OPEN_HAND.at(f),smooth((f-2)/2)*smooth((15-f)/2))
                : REACH.at(f);
        return new Sample(b,s,support(s),l);
    }

    // 210–345. The first reveal points left. After rolling the handle back through
    // the palm the glowing edge faces up and the right hand supports the far end.
    private static final Track EXAMINE = track(
            key(0,REST),shot(1,262,152,.489,-17,0,165),shot(2,258,151,.493,-7,9,145),
            shot(3,249,155,.52,-2,36,103),shot(4,228,153,.55,18,55,71),
            shot(5,201,151,.58,68,68,46),shot(6,181,146,.56,124,53,24),
            shot(7,153,139,.50,169,43,2),shot(8,139,134,.47,173,35,-8),
            shot(9,78,125,.44,182,15,-16),shot(10,38,118,.414,177,6,-33),
            shot(11,24,109,.409,166,1,-67),shot(12,22,90,.399,128,-4,-111),
            shot(13,42,76,.388,57,-9,-148),shot(14,68,71,.383,26,1,-164),
            shot(15,85,75,.388,7,12,-173),shot(16,91,82,.385,-5,21,-181),
            shot(17,94,86,.383,-11,28,-187),shot(18,91,97,.378,-25,36,-191),
            shot(19,86,123,.365,-68,33,-214),shot(20,74,128,.354,-95,22,-243),
            shot(21,57,131,.347,-164,20,-298),shot(22,77,129,.353,-180,18,-338),
            shot(23,190,144,.393,-191,16,-354),shot(24,202,146,.413,-192,16,-358),
            shot(26,194,142,.417,-191,17,-361),shot(29,190,141,.423,-190,17,-360),
            shot(35,188,141,.425,-190,17,-359),shot(42,189,143,.421,-191,17,-359),
            shot(49,191,142,.415,-191,17,-358),shot(51,192,144,.414,-191,17,-354),
            shot(52,197,154,.408,-187,17,-347),shot(53,211,170,.396,-181,14,-334),
            shot(54,222,193,.388,-159,7,-309),shot(55,229,187,.39,-113,-3,-277),
            shot(56,226,176,.407,-94,-6,-254),shot(57,216,169,.428,-57,-8,-230),
            shot(58,173,161,.453,-41,-8,-211),shot(59,143,153,.464,-35,-7,-200),
            shot(60,128,143,.473,-27,-6,-192),shot(61,102,127,.471,-21,-4,-184),
            shot(62,77,117,.443,-14,2,-175),shot(64,68,115,.416,-11,3,-167),
            shot(70,68,116,.411,-11,3,-170),shot(75,68,115,.41,-11,3,-181),
            shot(80,61,116,.409,-12,1,-196),shot(84,60,116,.406,-12,1,-200),
            shot(91,61,118,.404,-12,1,-198),shot(98,62,116,.407,-12,1,-195),
            shot(101,63,114,.41,-12,1,-192),shot(102,68,110,.428,-12,1,-188),
            shot(104,52,91,.454,-15,0,-183),shot(106,36,72,.46,-17,-1,-180),
            shot(108,36,62,.457,-17,-1,-179),shot(110,42,58,.465,-19,-1,-179),
            shot(111,83,76,.499,-23,-4,-180),shot(112,194,133,.487,-30,-7,-183),
            shot(113,241,158,.474,-38,-9,-185),shot(115,246,156,.473,-40,-9,-185),
            shot(119,245,154,.477,-39,-10,-187),shot(124,246,158,.478,-38,-9,-187),
            shot(127,267,169,.486,-36,-10,-185),shot(130,274,163,.49,-33,-10,-183),
            key(135,REST));
    private static final Track TOSS_PALM = track(
            shot(10,65,126,.409,0,0,-32),shot(12,44,112,.389,0,0,-26),
            shot(14,37,103,.36,0,0,-35),shot(16,44,107,.347,0,0,-24),
            shot(18,61,113,.337,0,0,-9),shot(20,73,115,.334,0,0,18),
            shot(21,90,118,.33,0,0,28),shot(22,124,127,.338,0,0,19),
            shot(23,233,146,.37,0,0,-13));
    private static final Track RELEASE = track(
            key(111,grip(EXAMINE.at(111))),shot(112,29,191,.43,0,0,-10),
            key(114,HIDDEN_HAND),key(126,HIDDEN_HAND),shot(128,225,212,.384,0,0,3),
            shot(130,262,161,.382,0,0,15),shot(132,244,145,.40,0,0,1),key(135,palm(REST)));
    private static Sample inspect(float f) {
        Pose b = EXAMINE.at(f);
        Pose s;
        // The right hand has already cleared the right edge before the first
        // turn. Carrying the sheath on the tip here swings it through the lens.
        if (f < 2) s = slide(b,.87f*smooth(f/2));
        else if (f < 5) s = Pose.mixShortest(slide(EXAMINE.at(2),.87f),AWAY,smooth((f-2)/3));
        else if (f < 102) s = AWAY;
        else if (f < 106) s = Pose.mixShortest(AWAY,slide(b,.84f),smooth((f-102)/4));
        else if (f < 110) s = slide(b,.84f-.17f*smooth((f-106)/4));
        else s = f < 113 ? close(b,EXAMINE.at(110),EXAMINE.at(113),.67f) : b;
        Pose l = Pose.mix(palm(b),grip(b),smooth(f/2));
        if (f > 10 && f < 23) l = Pose.mix(l,TOSS_PALM.at(f),smooth((f-10)/2)*smooth(23-f));
        if (f > 111) l = RELEASE.at(f);
        Pose r = support(s);
        if (f > 58 && f < 106) {
            Pose cradle = socket(b,.64f,.039f,.006f,28);
            r = Pose.mix(r,cradle,smooth((f-58)/5)*smooth((106-f)/5));
        }
        return new Sample(b,s,r,l);
    }

    // A pass lies in a plane through the camera. The guard and even the curved
    // end of the blade stay in that plane when the depth and pitch change.
    // Positive travel points towards the tip. Distance is in reference pixels.
    record Stroke(float angle, float first, float last, float life) {
        Key on(double frame,double travel,double depth,double pitch) {
            double a = Math.toRadians(angle);
            return shot(frame,160 + travel*Math.cos(a),90 - travel*Math.sin(a),depth,angle,pitch,90);
        }
    }
    private static final Stroke OUT = new Stroke(-22,2.35f,4.65f,5.5f);
    private static final Stroke ACROSS = new Stroke(179,3.55f,6.4f,5.2f);
    private static final Stroke FALL = new Stroke(40.5f,3.55f,6.45f,6.5f);
    private static final Stroke DROP = new Stroke(90,6.8f,9.35f,6.3f);
    Stroke stroke() {
        return switch (this) {
            case SLASH -> OUT; case RETURN -> ACROSS; case DIAGONAL -> FALL; case HEAVY -> DROP;
            default -> throw new IllegalStateException(name());
        };
    }

    // Keep a key on the cut plane beyond each lit interval. Otherwise the wrist
    // turn changes the incoming spline tangent before the blade clears the cut.
    // Between strikes the right hand leaves the scabbard and braces the pommel.
    // 681–706: the first diagonal clears the screen, then turns edge-on at the left.
    private static final Pose LEFT_STOP = shot(12,7,91,.653,143,38,203).pose();
    private static final Pose RIGHT_STOP = shot(10,303,115,.538,24,34,-21).pose();
    private static final Pose ALIGN = shot(0,187,155,.435,10,28,105).pose();
    private static final Track CUT = track(
            key(0,REST),shot(1,250,151,.508,-29,9,166),shot(1.65,219,124,.54,-23,17,119),
            OUT.on(2,39,.552,17),OUT.on(2.35,-36,.55,17),OUT.on(3,-174,.543,18),
            OUT.on(3.8,-329,.556,31),OUT.on(4.65,-440,.603,65),OUT.on(4.92,-457,.61,70),
            shot(5.7,-205,-23,.606,25,78,112),shot(7,-67,41,.594,86,64,154),
            shot(9,-6,84,.626,128,40,189),key(12,LEFT_STOP),key(19,LEFT_STOP),
            shot(20,11,90,.632,136,41,155),shot(21,39,95,.592,139,43,108),
            shot(22,55,92,.573,138,33,85),shot(23,60,95,.559,134,30,78),
            // Shorten the projected blade as it passes end-on through 705–706.
            // This keeps the tip moving right instead of kicking back upwards.
            shot(24,113,126,.505,124,43,70),shot(24.38,143,139,.483,88,68,80),
            shot(24.7,168,150,.456,31,55,94),key(25,ALIGN));
    // 794–827: two-hand horizontal follow-through and release of the right hand.
    private static final Track CROSS = track(
            key(0,LEFT_STOP),shot(1,2,77,.582,133,26,149),shot(2,-7,75,.534,152,17,106),
            shot(2.8,1,82,.527,170,15,93),ACROSS.on(3.25,107,.535,15),
            ACROSS.on(3.55,62,.54,15),ACROSS.on(4,-19,.548,16),ACROSS.on(5,-184,.554,24),
            ACROSS.on(5.75,-332,.568,45),ACROSS.on(6.4,-441,.593,69),ACROSS.on(6.62,-466,.6,73),
            shot(7.25,547,97,.601,137,78,74),shot(8.45,363,113,.555,65,61,26),
            key(10,RIGHT_STOP),key(20,RIGHT_STOP),shot(22,304,111,.58,58,43,18),
            shot(24,298,115,.541,73,28,62),shot(25,307,124,.521,59,19,91),
            shot(27,301,102,.45,47,6,121),shot(29,267,90,.423,32,-1,145),
            shot(31,237,93,.408,23,1,160),shot(32,223,119,.408,19,6,146),key(33,ALIGN));
    // 925–946 and 1461–1485 are distinct. One starts above the right shoulder,
    // the other brings both hands directly overhead for the vertical cut.
    private static final Track DOWN_LEFT = track(
            key(0,RIGHT_STOP),shot(1,294,66,.505,52,22,24),shot(2.4,291,-12,.468,54,16,73),
            FALL.on(3,154,.49,18),FALL.on(3.55,82,.518,18),FALL.on(4,-4,.538,20),
            FALL.on(5,-187,.55,27),FALL.on(5.8,-332,.56,42),FALL.on(6.45,-427,.59,68),
            FALL.on(6.69,-445,.597,71),shot(7.5,-129,378,.597,22,72,103),shot(10,37,337,.576,-9,44,140),
            key(14,LOW),key(20,LOW),key(21,LOW));
    private static final Track DOWN = track(
            key(0,REST),shot(.85,265,66,.416,6,7,159),shot(1.8,254,9,.366,29,15,140),
            // Pivot above the crosshair while the tip is off screen. Finish the
            // turn before accelerating down, then release only below the frame.
            shot(3.3,247,4,.355,30,16,134),shot(4.7,243,1,.358,35,16,131),
            shot(5.4,224,0,.385,49,17,119),shot(5.97,185,8,.439,73,17.6,99),
            DROP.on(6.45,59,.48,18),DROP.on(6.55,49,.492,18),
            DROP.on(6.8,15,.518,18),DROP.on(7,-20,.535,19),DROP.on(7.65,-130,.547,29),
            DROP.on(8.35,-269,.564,41),DROP.on(9.35,-379,.59,62),
            shot(10.6,161,457,.59,56,64,102),shot(12.5,170,358,.578,3,37,145),key(16,LOW),key(24,LOW));
    private static final Track RAISE_HAND = track(key(0,support(REST)),shot(1,211,135,.425,0,0,22),
            shot(2,171,58,.377,0,0,26),key(3,socket(DOWN.at(3),-.24f,0,0,31)));

    // Shared recovery: lay the flat against the scabbard, drag the blade clear of
    // the mouth, pause on the bright edge, slide it home, then relax the left palm.
    private static final Track RECOVER = track(
            key(0,ALIGN),shot(1,214,143,.406,12,8,103),shot(3,233,137,.404,10,4,101),
            shot(7,235,147,.409,6,4,108),shot(10,226,151,.418,1,3,119),
            shot(12,219,147,.42,-4,4,128),shot(14,202,137,.427,-7,2,142),
            shot(17,174,125,.434,-12,0,161),shot(20,158,117,.437,-16,-2,176),
            shot(22,146,112,.439,-19,-2,179),shot(27,140,111,.436,-19,-3,178),
            shot(32,138,111,.435,-19,-3,177),shot(35,144,111,.441,-20,-4,177),
            shot(36.55,157,112,.451,-21,-5,177),shot(37.25,195,126,.463,-25,-6,177),
            shot(38,270,159,.48,-31,-9,176),
            shot(40,270,157,.484,-33,-10,174),shot(44,267,154,.485,-35,-10,175),key(53,REST));
    private static Sample recover(float f) {
        Pose b = RECOVER.at(f);
        Pose across = socket(b,.125f,.012f,-.025f,0);
        Pose tip = new Pose(across.x(),across.y(),across.z(),-88,8,179);
        Pose s;
        if (f < 10) s = Pose.mixShortest(AWAY,tip,smooth(f/1.35f));
        else if (f < 20) s = Pose.mixShortest(tip,AWAY,smooth((f-10)/9));
        else if (f < 30) s = Pose.mixShortest(AWAY,slide(b,.82f),smooth((f-20)/10));
        else if (f < 34) s = slide(b,.82f-.42f*smooth((f-30)/4));
        else if (f < 38) s = close(b,RECOVER.at(34),RECOVER.at(38),.4f);
        else s = b;
        return new Sample(b,s,support(s),Pose.mix(grip(b),palm(b),smooth((f-44)/9)));
    }
    private Sample strike(float f) {
        int start = switch (this) { case SLASH -> 25; case RETURN -> 33; case DIAGONAL -> 21; default -> 24; };
        if (f >= start) {
            float u = (f-start)/(frames-start);
            if (this == DIAGONAL || this == HEAVY) {
                if (u < .12f) return held(Pose.mixShortest(LOW,RECOVER.at(7),smooth(u/.12f)),AWAY);
                Sample result = recover(7+46*(u-.12f)/.88f);
                float w = smooth((u-.12f)/.044f);
                return w >= 1 ? result : held(result.blade,Pose.mixShortest(AWAY,result.sheath,w));
            }
            return recover(53*u);
        }
        Pose b = switch (this) { case SLASH -> CUT.at(f); case RETURN -> CROSS.at(f);
            case DIAGONAL -> DOWN_LEFT.at(f); default -> DOWN.at(f); };
        float twoHands = switch (this) {
            case RETURN -> smooth((23-f)/3);
            case DIAGONAL -> smooth((13-f)/4);
            case HEAVY -> smooth((15-f)/4);
            default -> 0;
        };
        Pose s = AWAY;
        if (this == HEAVY) s = Pose.mixShortest(REST,AWAY,smooth(f/1.6f));
        else if (this == SLASH) {
            if (f < 1) s = slide(b,.86f*smooth(f));
            else if (f < 3) s = Pose.mixShortest(slide(b,.86f),AWAY,smooth((f-1)/2));
        }
        Pose r = this == HEAVY && f < 3 ? RAISE_HAND.at(f) : Pose.mix(support(s),socket(b,-.24f,0,0,31),twoHands);
        Pose l = this == SLASH || this == HEAVY ? Pose.mix(palm(b),grip(b),smooth(f)) : grip(b);
        return new Sample(b,s,r,l);
    }

    // Repeatable adaptation of the open-hand turn around 221–232. The two extra
    // keys give the Hermite spline matching velocities on both sides of the seam.
    private static final Track TWIRL = track(
            shot(-2,51,133,.50,-153,16,8),shot(0,41,119,.491,-180,21,-12),
            shot(2,34,94,.48,-221,20,-37),shot(3,53,76,.454,-276,17,-76),
            shot(4,83,73,.446,-315,20,-131),shot(5,107,85,.457,-345,23,-163),
            shot(7,127,105,.469,-365,27,-189),shot(8,122,116,.465,-381,32,-211),
            shot(10,100,143,.459,-421,28,-250),shot(11,83,145,.474,-457,23,-284),
            shot(13,51,133,.50,-513,16,-352),shot(15,41,119,.491,-540,21,-372),
            shot(17,34,94,.48,-581,20,-397));
    private static Pose spinPalm(Pose b,float f) {
        return grip(b).shift(0,0,.022f,0,0,(float)Math.sin(2*Math.PI*f/15)*31);
    }
    private static Sample spin(float f) {
        Pose b = TWIRL.at(f);
        return new Sample(b,AWAY,support(AWAY),spinPalm(b,f),true);
    }
    // A shortest-path blend to rest reverses the turn. Continue through the
    // palm, catch the handle and bring the sheath to the edge before closing.
    private static final Track CATCH = track(key(-2,TWIRL.at(-2)),key(0,TWIRL.at(0)),key(2,TWIRL.at(2)),
            shot(3,54,82,.458,-276,17,-76),shot(4,88,87,.451,-316,14,-131),
            shot(5,125,107,.445,-364,5,-169),shot(6,156,116,.452,-379,-3,-183),
            shot(7,208,134,.465,-385,-6,-183),key(8.5,REST));
    static Sample finishSpin(Sample from,float time) {
        float f = time*30;
        if (f >= 8.5f) return IDLE.at(time-8.5f/30);
        Pose b = CATCH.at(f);
        Pose s = f < 2 ? AWAY : f < 6 ? Pose.mixShortest(AWAY,slide(CATCH.at(6),.38f),smooth((f-2)/4))
                : close(b,CATCH.at(6),REST,.38f);
        Pose l = Pose.mix(spinPalm(b,f),grip(b),smooth((f-2)/3));
        Sample sample = new Sample(b,s,support(s),Pose.mix(l,palm(b),smooth((f-7)/1.5f)));
        return f >= 2 ? sample : sample.enterFrom(from,spin(0),smooth(f/2));
    }
    private static final Track STOW = track(key(0,REST),shot(2,256,151,.49,-32,-9,175),
            shot(5,279,173,.498,-37,-7,171),shot(8,303,219,.512,-48,0,171),
            k(12,.593,-.884,-.56,-51,4,174));
    Sample at(float time) {
        float f = Math.max(0,time)*30;
        if (this == IDLE || this == SPIN) f %= frames;
        else f = Math.min(frames,f);
        return switch (this) {
            case IDLE -> idle(f);
            case DRAW -> draw(f);
            case INSPECT -> inspect(f);
            case SPIN -> spin(f);
            case SHEATHE -> {
                Pose p = STOW.at(f);
                yield new Sample(p,p,support(p),Pose.mix(palm(p),grip(p),smooth(f/4)));
            }
            default -> strike(f);
        };
    }
}
