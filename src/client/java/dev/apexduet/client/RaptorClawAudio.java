package dev.apexduet.client;

import java.util.Locale;

final class RaptorClawAudio {
    static String event(String clip) {
        return switch (clip) {
            case "sprint_to_idle", "melee_kill_controlvar" -> null;
            case "melee_idle_friendly" -> "raptor.melee_idle";
            case "melee_crouch_friendly" -> "raptor.melee_crouch_stab";
            case "melee_jump_kick" -> "raptor.melee_jump";
            default -> "raptor." + clip.toLowerCase(Locale.ROOT);
        };
    }

    private RaptorClawAudio() {}
}
