package dev.apexduet.client;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.player.Player;

/** Keep the last visible pose for each observer-side actor, including interrupted blends. */
final class RaikiriRemote {
    private static final Map<Player, RaikiriRemote> VIEWS = new WeakHashMap<>();
    private RaikiriMotion previous;
    private RaikiriMotion.Sample from;
    private long seen;
    private int sequence;
    private float time;

    static RaikiriMotion.Sample entry(Player actor, HeirloomPoseClient.Track track, RaikiriMotion action) {
        var view = VIEWS.computeIfAbsent(actor, ignored -> new RaikiriRemote());
        long now = actor.level().getGameTime();
        if (view.previous == null || now < view.seen || now - view.seen > 5) {
            view.from = null;
        } else {
            // A periodic refresh also changes sequence, but keeps the elapsed animation time.
            boolean restarted = track.sequence() != view.sequence && track.time() < view.time && track.time() < .2f;
            if (action != view.previous || restarted)
                view.from = RaikiriHands.pose(view.previous, view.time, view.from);
        }
        view.previous = action;
        view.seen = now;
        view.sequence = track.sequence();
        view.time = track.time();
        return view.from;
    }

    private RaikiriRemote() {}
}
