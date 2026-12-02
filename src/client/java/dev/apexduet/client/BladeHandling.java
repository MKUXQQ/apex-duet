package dev.apexduet.client;

import static dev.apexduet.client.BladeInspection.mark;
import static dev.apexduet.client.Motion.*;

final class BladeHandling {
    private static final Pose OUT_R=new Pose(.62f,-.86f,-.76f,210,39,90);
    private static final Pose OUT_L=new Pose(-.58f,-.85f,-.75f,-25,33,107);

    // Landing, reverse grip, quick right sweep, right toss, double toss, then four moving draws.
    private static final Track[] DRAW_R={
        track(key(0,OUT_R),mark(.11,.85,.57,.70,.51,1.00,109),mark(.23,.86,.55,.70,.51,.99,110),
                mark(.35,.81,.57,.72,.54,.34,88),mark(.49,.57,.79,.70,.25,.71,62),
                mark(.62,.82,.79,.65,1.00,.53,98),k(.69,.54,-.66,-.73,102,43,75),
                mark(.80,.64,1.01,.71,.46,.16,32),mark(.90,.59,.91,.70,.25,.13,8),key(1,R)),
        track(key(0,OUT_R),mark(.24,.52,.87,.60,.88,.35,94),mark(.48,.76,.82,.67,.53,.39,52),
                mark(.77,.72,.83,.69,.14,.59,12),key(1,R)),
        track(key(0,OUT_R),k(.22,.34,-.61,-.74,37,38,5),
                mark(.43,.81,.77,.70,.44,.68,47),mark(.70,.70,.87,.71,.25,.67,28),key(1,R)),
        track(key(0,OUT_R),k(.18,.18,-.49,-.64,111,25,88),k(.44,.33,-.46,-.72,115,32,77),
                mark(.67,.71,.82,.69,.34,.55,44),mark(.87,.68,.75,.70,.16,.42,1),key(1,R)),
        track(key(0,OUT_R),k(.15,.56,-.45,-.68,239,20,110),k(.36,.51,-.28,-.68,246,22,94),
                k(.59,.36,-.49,-.72,154,46,93),k(.78,.31,-.41,-.66,130,34,41),key(1,R)),
        track(key(0,OUT_R),k(.23,.64,-.72,-.69,244,46,117),
                mark(.54,.98,.47,.73,.83,.78,139),mark(.83,.98,.29,.71,.66,.46,126),key(1,RUN_R)),
        track(key(0,OUT_R),mark(.31,.83,.87,.68,.89,.29,72),mark(.50,.89,.67,.70,.61,.31,90),
                mark(.72,.96,.38,.72,.67,.50,122),key(1,RUN_R)),
        track(key(0,OUT_R),k(.19,.32,-.65,-.72,24,31,26),k(.40,.36,-.38,-.67,17,27,63),
                k(.63,.58,-.22,-.67,92,36,87),mark(.82,.96,.38,.70,.70,.53,118),key(1,RUN_R)),
        track(key(0,OUT_R),mark(.24,.88,.79,.69,.56,1.06,96),
                mark(.44,.95,.58,.65,1.02,.16,155),k(.64,.79,.02,-.68,203,64,137),
                mark(.83,.96,.30,.71,.67,.42,124),key(1,RUN_R))
    };
    private static final Track[] DRAW_L={
        track(key(0,OUT_L),mark(.11,.15,.57,.70,.49,1.00,-110),mark(.23,.14,.55,.70,.49,.99,-111),
                mark(.35,.19,.57,.72,.46,.34,-83),mark(.49,.39,.84,.73,.64,.63,-61),
                k(.63,-.39,-.64,-.71,87,45,-88),mark(.79,.43,1.04,.72,.59,.07,-38),
                mark(.90,.37,.95,.70,.62,.46,-10),key(1,L)),
        track(key(0,OUT_L),k(.28,-.35,-.64,-.73,-73,49,99),mark(.54,.39,.89,.67,.45,.48,76),
                mark(.77,.32,.92,.67,.78,.75,39),key(1,L)),
        track(key(0,OUT_L),k(.39,-.50,-.73,-.72,-22,60,91),
                mark(.68,.33,.94,.66,.80,.71,47),key(1,L)),
        track(key(0,OUT_L),k(.28,-.48,-.68,-.72,109,35,94),
                mark(.53,.29,.89,.69,.45,.46,61),mark(.78,.32,.87,.70,.73,.63,29),key(1,L)),
        track(key(0,OUT_L),k(.17,-.54,-.44,-.67,-64,25,104),k(.41,-.48,-.32,-.69,-59,21,117),
                k(.60,-.32,-.49,-.74,58,42,108),k(.81,-.24,-.40,-.70,39,39,50),key(1,L)),
        track(key(0,OUT_L),k(.24,-.48,-.66,-.71,9,24,79),mark(.50,.26,.95,.69,.12,.80,119),
                mark(.74,.42,.91,.73,.13,.80,141),key(1,RUN_L)),
        track(key(0,OUT_L),k(.31,-.41,-.70,-.70,-63,23,78),mark(.55,.39,.94,.72,.20,.78,121),
                mark(.82,.43,.88,.71,.16,.79,147),key(1,RUN_L)),
        track(key(0,OUT_L),k(.37,-.44,-.71,-.72,70,46,68),
                mark(.58,.30,.96,.70,.10,.85,103),mark(.79,.43,.91,.71,.15,.79,136),key(1,RUN_L)),
        track(key(0,OUT_L),k(.26,-.43,-.73,-.69,-65,51,75),
                k(.50,-.20,-.52,-.73,-27,48,129),mark(.73,.42,.90,.72,.11,.81,153),key(1,RUN_L))
    };

    private static final Pose READY_R=new Pose(.59f,-.12f,-.58f,154,23,-55);
    private static final Pose READY_L=new Pose(-.56f,-.13f,-.61f,26,21,67);
    private static final Pose HIGH_R=new Pose(.58f,.29f,-.57f,95,18,119);
    private static final Pose HIGH_L=new Pose(-.58f,.29f,-.57f,85,17,-119);
    private static final Pose HAUL_R=new Pose(.66f,.57f,-.43f,83,52,155);
    private static final Pose HAUL_L=new Pose(-.62f,.56f,-.44f,102,50,-148);
    private static final Pose CENTER_R=new Pose(.04f,-.11f,-.96f,159,78,73);
    private static final Pose CENTER_L=new Pose(-.05f,-.13f,-.96f,35,78,-72);
    private static final Pose ACROSS_R=new Pose(-.37f,-.02f,-.72f,137,30,103);
    private static final Pose ACROSS_L=new Pose(.35f,-.03f,-.75f,41,31,-95);
    private static final Pose SIDE_R=new Pose(.98f,.21f,-.53f,-13,53,72);
    private static final Pose SIDE_L=new Pose(-.98f,.18f,-.54f,191,51,-76);
    private static final Pose CATCH_R=new Pose(.045f,-.38f,-.70f,125,35,61);
    private static final Pose CATCH_L=new Pose(-.045f,-.38f,-.70f,51,35,-52);
    private static final Pose BOTTOM_R=new Pose(.45f,-.90f,-.61f,241,57,106);
    private static final Pose BOTTOM_L=new Pose(-.45f,-.90f,-.60f,-44,52,-100);

    private static final float[][] BEATS={
        {.07f,.20f,.31f,.53f,.79f},{.08f,.22f,.31f,.49f,.74f},
        {.13f,.24f,.33f,.61f,.83f},{.11f,.28f,.38f,.51f,.78f},
        {.12f,.24f,.35f,.59f,.80f},{.09f,.22f,.33f,.51f,.77f},
        {.07f,.20f,.32f,.55f,.80f},{.10f,.23f,.36f,.56f,.78f},
        {.14f,.26f,.39f,.56f,.79f},{.12f,.26f,.39f,.61f,.84f}
    };
    private static Track swing(int n,Pose start,Pose wind,Pose contact,Pose through,Pose hold,Pose catchPose){
        float[] b=BEATS[n];
        return track(key(0,start),key(b[0],wind),key(b[1],contact),key(b[2],through),
                key(b[3],hold),key(b[4],catchPose),key(1,start));
    }
    private static final Track[] STRIKE_R={
        swing(0,R,READY_R,ACROSS_R,SIDE_L,BOTTOM_R,CATCH_R),
        swing(1,R,LOW_R,BOTTOM_R,BOTTOM_R,BOTTOM_R,CATCH_R),
        swing(2,R,HAUL_R,CENTER_R,BOTTOM_L,BOTTOM_R,CATCH_R),
        swing(3,R,OUT_R,CENTER_R,ACROSS_R,BOTTOM_R,CATCH_R),
        swing(4,R,CATCH_R,CENTER_R,ACROSS_R,BOTTOM_R,LOW_R),
        swing(5,LOW_R,LOW_R,OUT_R,SIDE_R,BOTTOM_R,CATCH_R),
        swing(6,RUN_R,RUN_R,SIDE_R,OUT_R,BOTTOM_R,READY_R),
        swing(7,RUN_R,HIGH_R,ACROSS_R,SIDE_L,BOTTOM_R,READY_R),
        swing(8,RUN_R,HAUL_R,CENTER_R,BOTTOM_R,BOTTOM_R,READY_R),
        swing(9,R,READY_R,OUT_R,SIDE_R,OUT_R,CATCH_R)
    };
    private static final Track[] STRIKE_L={
        swing(0,L,LOW_L,BOTTOM_L,BOTTOM_L,BOTTOM_L,CATCH_L),
        swing(1,L,READY_L,ACROSS_L,SIDE_R,BOTTOM_L,CATCH_L),
        swing(2,L,HAUL_L,CENTER_L,BOTTOM_R,BOTTOM_L,CATCH_L),
        swing(3,L,OUT_L,LOW_L,BOTTOM_L,BOTTOM_L,CATCH_L),
        swing(4,L,CATCH_L,CENTER_L,ACROSS_L,BOTTOM_L,LOW_L),
        swing(5,LOW_L,READY_L,ACROSS_L,SIDE_R,BOTTOM_L,CATCH_L),
        swing(6,RUN_L,READY_L,ACROSS_L,SIDE_R,BOTTOM_L,CATCH_L),
        swing(7,RUN_L,RUN_L,SIDE_L,OUT_L,BOTTOM_L,CATCH_L),
        swing(8,RUN_L,HAUL_L,CENTER_L,BOTTOM_L,BOTTOM_L,CATCH_L),
        swing(9,L,READY_L,OUT_L,SIDE_L,OUT_L,CATCH_L)
    };

    static Track draw(boolean right,int style){return (right?DRAW_R:DRAW_L)[style];}
    static Track strike(boolean right,int style){return (right?STRIKE_R:STRIKE_L)[style];}
}
