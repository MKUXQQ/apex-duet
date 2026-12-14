package dev.apexduet.client;

/** Stateless complete-source cues. frNN times are candidates, not recovered notifies. */
final class KunaiAudio {
    public record Cue(float seconds, String event) {}
    private static final Cue[] NONE = new Cue[0];

    static Cue[] cues(String clipName) {
        if (clipName == null) return NONE;
        return switch (clipName) {
            case "drawfirst" -> new Cue[]{
                new Cue(0.000000f, "kunai.firstdraw")
            };
            case "regrip_to_crouch" -> new Cue[]{
                new Cue(0.000000f, "kunai.grip_standard2reverse")
            };
            case "regrip_to_idle" -> new Cue[]{
                new Cue(0.000000f, "kunai.grip_reverse2standard")
            };
            case "idle" -> new Cue[]{
                new Cue(0.000000f, "kunai.idle_sparks")
            };
            case "melee_idle_swipe" -> new Cue[]{
                new Cue(0.000000f, "kunai.melee_swipe")
            };
            case "melee_idle" -> new Cue[]{
                new Cue(0.000000f, "kunai.melee_stab")
            };
            case "draw_asl" -> new Cue[]{
                new Cue(0.033333f, "kunai.draw_asl_p1"),
                new Cue(0.833333f, "kunai.draw_asl_p2.foley"),
                new Cue(0.833333f, "kunai.draw_asl_p2.sfx")
            };
            case "draw_braceScrape" -> new Cue[]{
                new Cue(0.033333f, "kunai.draw_bracescrape.foley"),
                new Cue(0.033333f, "kunai.draw_bracescrape.sfx")
            };
            case "draw_pinkySpin" -> new Cue[]{
                new Cue(0.033333f, "kunai.draw_pinkyspin.foley"),
                new Cue(0.033333f, "kunai.draw_pinkyspin.sfx")
            };
            case "draw_slamDown" -> new Cue[]{
                new Cue(0.033333f, "kunai.draw_slamdown_p1.foley"),
                new Cue(0.033333f, "kunai.draw_slamdown_p1.sfx"),
                new Cue(0.833333f, "kunai.draw_slamdown_p2.foley"),
                new Cue(0.833333f, "kunai.draw_slamdown_p2.sfx")
            };
            case "drawsprint_voidwalker" -> new Cue[]{
                new Cue(0.033333f, "kunai.drawsprint_sfx_voidwalker_portal_open.background"),
                new Cue(0.033333f, "kunai.drawsprint_sfx_voidwalker_portal_open.sfx"),
                new Cue(0.400000f, "kunai.drawsprint_voidwalker_p1"),
                new Cue(1.566667f, "kunai.drawsprint_voidwalker_p2"),
                new Cue(2.766667f, "kunai.drawsprint_sfx_voidwalker_portal_closes")
            };
            case "inspect" -> new Cue[]{
                new Cue(0.100000f, "kunai.inspect_basic_p1"),
                new Cue(1.500000f, "kunai.inspect_basic_p2"),
                new Cue(4.200000f, "kunai.inspect_basic_p3")
            };
            case "inspect_file" -> new Cue[]{
                new Cue(0.033333f, "kunai.inspect_file_p1"),
                new Cue(3.200000f, "kunai.inspect_file_p2"),
                new Cue(6.500000f, "kunai.inspect_file_p3"),
                new Cue(9.800000f, "kunai.inspect_file_p4")
            };
            case "inspect_fly" -> new Cue[]{
                new Cue(0.033333f, "kunai.inspect_fly_p1.foley"),
                new Cue(0.033333f, "kunai.inspect_fly_p1.sfx"),
                new Cue(3.633333f, "kunai.inspect_fly_p2.foley"),
                new Cue(3.633333f, "kunai.inspect_fly_p2.sfx"),
                new Cue(7.000000f, "kunai.inspect_fly_p3.foley"),
                new Cue(7.000000f, "kunai.inspect_fly_p3.sfx"),
                new Cue(8.833333f, "kunai.inspect_fly_p4.foley"),
                new Cue(8.833333f, "kunai.inspect_fly_p4.sfx")
            };
            case "inspect_insignia" -> new Cue[]{
                new Cue(0.033333f, "kunai.inspect_insignia_p1.foley"),
                new Cue(0.033333f, "kunai.inspect_insignia_p1.sfx"),
                new Cue(1.466667f, "kunai.inspect_insignia_charged"),
                new Cue(2.000000f, "kunai.inspect_insignia_p2.foley"),
                new Cue(2.000000f, "kunai.inspect_insignia_p2.sfx")
            };
            case "inspect_portal" -> new Cue[]{
                new Cue(0.033333f, "kunai.inspect_portalcatch_p1.foley"),
                new Cue(0.033333f, "kunai.inspect_portalcatch_p1.sfx"),
                new Cue(0.933333f, "kunai.inspect_portalcatch_p2.foley"),
                new Cue(0.933333f, "kunai.inspect_portalcatch_p2.sfx"),
                new Cue(3.166667f, "kunai.inspect_portalcatch_p3_foley"),
                new Cue(3.166667f, "kunai.inspect_portalcatch_p3_sfx"),
                new Cue(6.500000f, "kunai.inspect_portalcatch_p4.foley"),
                new Cue(6.500000f, "kunai.inspect_portalcatch_p4.sfx")
            };
            case "inspect_sweaty" -> new Cue[]{
                new Cue(0.033333f, "kunai.inspect_sweaty_p1"),
                new Cue(4.366667f, "kunai.inspect_sweaty_p2")
            };
            case "inspect_generic" -> new Cue[]{
                new Cue(0.100000f, "kunai.inspect_basic_p1"),
                new Cue(1.500000f, "kunai.inspect_basic_p2"),
                new Cue(4.200000f, "kunai.inspect_basic_p3")
            };
            case "kunai_spin" -> new Cue[]{
                new Cue(0.000000f, "kunai.grip_standard2reverse"),
                new Cue(0.933333f, "kunai.grip_reverse2standard")
            };
            // No guessed sounds for unverified draws or kicks.
            default -> NONE;
        };
    }

    /** First layer only for legacy callers; cues() retains timing and parallel layers. */
    static String event(String clipName) {
        Cue[] cues = cues(clipName);
        return cues.length == 0 ? null : cues[0].event();
    }

    private KunaiAudio() {}
}
