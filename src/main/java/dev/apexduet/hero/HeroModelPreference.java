package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Per-player model override, stored on the server and synchronized to every tracking client. */
public final class HeroModelPreference {
    public static final int ACTION_NONE = 0;
    public static final int ACTION_ABILITY = 1;
    public static final int ACTION_ULTIMATE = 2;

    public record ActionEvent(int legend, int action, long gameTime) {
        private static final ActionEvent NONE = new ActionEvent(HeroState.NONE, ACTION_NONE, 0);
        private static final StreamCodec<ByteBuf, ActionEvent> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ActionEvent::legend,
                ByteBufCodecs.VAR_INT, ActionEvent::action,
                ByteBufCodecs.VAR_LONG, ActionEvent::gameTime,
                ActionEvent::new);

        private boolean present() { return action != ACTION_NONE; }
    }

    record Data(boolean enabled, int legend, ActionEvent actionEvent) {
        private static final Data DEFAULT = new Data(false, HeroState.NONE, ActionEvent.NONE);
        // Action events belong to this play session. Persist only the model choice.
        static final Codec<Data> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("enabled", false).forGetter(Data::enabled),
                Codec.intRange(HeroState.NONE, HeroState.PATHFINDER).optionalFieldOf("legend", HeroState.NONE).forGetter(Data::legend)
        ).apply(i, (enabled, legend) -> new Data(enabled, legend, ActionEvent.NONE)));
        static final StreamCodec<ByteBuf, Data> STREAM = StreamCodec.composite(
                ByteBufCodecs.BOOL, Data::enabled,
                ByteBufCodecs.VAR_INT, Data::legend,
                ActionEvent.STREAM, Data::actionEvent,
                Data::new);

        private Data with(boolean enabled, int legend) {
            ActionEvent event = enabled && this.enabled && legend == this.legend ? actionEvent : ActionEvent.NONE;
            return new Data(enabled, legend, event);
        }
    }

    private static final AttachmentType<Data> PREFERENCE = AttachmentRegistry.create(
            Duet.id("hero_model_preference"), builder -> builder
                    .persistent(Data.CODEC)
                    .copyOnDeath()
                    .syncWith(Data.STREAM, AttachmentSyncPredicate.all()));

    public static void init() {
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> clearAction(newPlayer));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Data current = data(player);
                int selected = Heroes.state(player).legend();
                if (current.legend() != selected) set(player, current.with(current.enabled(), selected));
                else if (current.actionEvent().present()
                        && player.level().getGameTime() - current.actionEvent().gameTime() > 20L * 30L)
                    clearAction(player);
            }
        });
    }

    public static boolean enabled(Player player) {
        return data(player).enabled();
    }

    /** Uses the same IDs as the hero selection, including NONE when the terminal is cleared. */
    public static int legend(Player player) {
        return data(player).legend();
    }

    public static ActionEvent actionEvent(Player player) {
        return data(player).actionEvent();
    }

    public static void set(ServerPlayer player, boolean enabled) {
        Data current = data(player);
        int selected = Heroes.state(player).legend();
        if (current.enabled() != enabled || current.legend() != selected)
            set(player, current.with(enabled, selected));
    }

    public static void recordAction(ServerPlayer player, int action, long gameTime) {
        if (action != ACTION_ABILITY && action != ACTION_ULTIMATE) return;
        Data current = data(player);
        int selected = Heroes.state(player).legend();
        if (!current.enabled() || selected == HeroState.NONE) return;
        set(player, new Data(true, selected, new ActionEvent(selected, action, gameTime)));
    }

    private static void clearAction(ServerPlayer player) {
        Data current = data(player);
        if (current.actionEvent().present())
            set(player, new Data(current.enabled(), Heroes.state(player).legend(), ActionEvent.NONE));
    }

    private static Data data(Player player) {
        return ((AttachmentTarget) player).getAttachedOrElse(PREFERENCE, Data.DEFAULT);
    }

    private static void set(ServerPlayer player, Data value) {
        ((AttachmentTarget) player).setAttached(PREFERENCE, value);
    }

    private HeroModelPreference() {}
}
