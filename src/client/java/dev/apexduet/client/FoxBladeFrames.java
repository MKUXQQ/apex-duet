package dev.apexduet.client;

import static dev.apexduet.client.FoxBladeMotion.*;

final class FoxBladeFrames {
    private static final Track IDLE_R=new Track(r(0)), IDLE_L=new Track(l(0));
    // Riot pink 60 fps, redraw onset .50 s. A full first acquisition is not shown;
    // DRAW keeps an offscreen entry, then follows the same visible palm-side turn.
    private static final Track DRAW_R=new Track(
        k(0,292,249,76,415,289,111,125,65,40),
        wrist(k(1.5f,280,174,77,258,164,167,154,55,42),14),
        wrist(g(3,252,128,78,289,100,158,142,48,43,253,137),32),
        wrist(g(4.5f,246,124,77,214,106,165,108,48,44,246,133),40),
        wrist(g(6,242,125,76,112,150,119,55,48,44,242,129),34),
        wrist(g(7.5f,237,124,75,98,216,86,8,48,44,237,126),24),
        wrist(g(9,233,124,75,200,257,82,-58,47,43,232,122),14),
        wrist(g(10.5f,231,124,76,351,144,105,-138,47,43,230,120),8),
        wrist(g(12,229,126,78,349,142,114,-186,46,42,228,122),5),
        wrist(g(13.5f,226,133,80,346,147,116,-203,44,42,225,130),2),
        k(15,221,142,82,341,149,117,-208,42,41),
        k(18,194,147,82,292,147,130,-208,36,40),
        k(21,168,134,84,250,119,136,-208,31,40),
        k(24,154,126,86,235,111,137,-208,29,40),r(26));
    private static final Track DRAW_L=new Track(
        k(0,-57,257,63,-191,302,83,47,133,41),
        k(6,-40,238,65,-170,283,88,48,137,42),
        k(9,10,192,68,-99,126,110,103,140,43),
        wrist(g(10.5f,55,164,70,-18,124,141,142,139,44,61,166),-16),
        wrist(g(12,80,138,73,153,115,146,174,135,44,90,141),-32),
        wrist(g(13.5f,85,137,72,211,171,107,151,132,44,90,145),-42),
        // The ornament between the fingers is the pommel; the blade points below frame.
        wrist(g(15,87,139,70,121,244,94,107,131,45,90,148),-44),
        wrist(g(16.5f,91,141,69,-23,228,92,71,131,45,96,148),-32),
        wrist(g(18,106,144,69,-18,208,94,52,132,44,111,148),-18),
        wrist(g(19.5f,126,151,67,-2,196,93,51,130,44,129,154),-8),
        k(21,144,158,64,12,188,89,52,127,44),
        k(24,157,162,62,22,184,86,53,125,44),l(26));
    // The two filmed redraws share this right-first roll, not a repeated idle cycle.
    private static final Track REDRAW_R=new Track(
        k(0,292,249,76,415,289,111,125,65,40),
        wrist(k(.5f,288,224,76,363,247,130,135,62,41),4),
        wrist(k(1.5f,280,174,77,258,164,167,154,55,42),14),
        wrist(g(3,252,128,78,289,100,158,142,48,43,253,137),32),
        wrist(g(4.5f,246,124,77,214,106,165,108,48,44,246,133),40),
        wrist(g(6,242,125,76,112,150,119,55,48,44,242,129),34),
        wrist(g(7.5f,237,124,75,98,216,86,8,48,44,237,126),24),
        wrist(g(9,233,124,75,200,257,82,-58,47,43,232,122),14),
        wrist(g(10.5f,231,124,76,351,144,105,-138,47,43,230,120),8),
        wrist(g(12,229,126,78,349,142,114,-186,46,42,228,122),5),
        wrist(g(13.5f,226,133,80,346,147,116,-203,44,42,225,130),2),
        k(15,221,142,82,341,149,117,-208,42,41),
        k(18,194,147,82,292,147,130,-208,36,40),
        k(21,168,134,84,250,119,136,-208,31,40),
        k(24,154,126,86,235,111,137,-208,29,40),r(26));
    private static final Track REDRAW_L=new Track(
        k(0,-57,257,63,-191,302,83,47,133,41),
        k(.5f,-56,255,63,-189,300,83,47,133,41),
        k(6,-40,238,65,-170,283,88,48,137,42),
        k(9,10,192,68,-99,126,110,103,140,43),
        wrist(g(10.5f,55,164,70,-18,124,141,142,139,44,61,166),-16),
        wrist(g(12,80,138,73,153,115,146,174,135,44,90,141),-32),
        wrist(g(13.5f,85,137,72,211,171,107,151,132,44,90,145),-42),
        wrist(g(15,87,139,70,121,244,94,107,131,45,90,148),-44),
        wrist(g(16.5f,91,141,69,-23,228,92,71,131,45,96,148),-32),
        wrist(g(18,106,144,69,-18,208,94,52,132,44,111,148),-18),
        wrist(g(19.5f,126,151,67,-2,196,93,51,130,44,129,154),-8),
        k(21,144,158,64,12,188,89,52,127,44),
        k(24,157,162,62,22,184,86,53,125,44),l(26));
    // Switch-away is not shown in isolation; move both grips below frame with the hands.
    private static final Track SHEATHE_R=new Track(r(0),
        k(4,157,136,79,237,133,139,146,32,43),
        k(8,180,159,72,249,185,145,120,36,47),
        k(12,218,198,68,303,247,123,85,47,47),
        k(16,249,246,73,326,302,125,76,50,43));
    private static final Track SHEATHE_L=new Track(l(0),
        k(3,154,169,59,28,197,90,58,123,44),
        k(7,132,184,61,32,237,102,71,121,46),
        k(11,93,210,65,2,273,113,94,128,44),
        k(16,65,250,69,-21,307,119,102,132,41));
    static Track clip(Clip c,boolean right){
        return switch(c){
            case IDLE -> right?IDLE_R:IDLE_L;
            case DRAW -> right?DRAW_R:DRAW_L;
            case REDRAW -> right?REDRAW_R:REDRAW_L;
            case INSPECT -> right?FoxBladeInspectFrames.R:FoxBladeInspectFrames.L;
            case SLASH_RIGHT -> right?FoxBladeAttackFrames.RIGHT_R:FoxBladeAttackFrames.RIGHT_L;
            case SLASH_LEFT -> right?FoxBladeAttackFrames.LEFT_R:FoxBladeAttackFrames.LEFT_L;
            case COMBO_FINISH -> right?FoxBladeAttackFrames.STAB_R:FoxBladeAttackFrames.STAB_L;
            case HEAVY -> right?FoxBladeAttackFrames.HEAVY_R:FoxBladeAttackFrames.HEAVY_L;
            case SHEATHE -> right?SHEATHE_R:SHEATHE_L;
        };
    }
    private FoxBladeFrames(){}
}
