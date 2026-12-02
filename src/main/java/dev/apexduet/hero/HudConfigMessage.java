package dev.apexduet.hero;

import dev.apexduet.Duet;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record HudConfigMessage(int action, float scale, int x, int y) implements CustomPacketPayload {
    public static final int SHOW = 0, SCALE = 1, POS = 2, RESET = 3;
    public static final float MIN_SCALE = .5f, MAX_SCALE = 3f;
    public static final int MAX_OFFSET = 32768;
    public static final Type<HudConfigMessage> TYPE = new Type<>(Duet.id("hud_config"));
    static final StreamCodec<ByteBuf, HudConfigMessage> STREAM = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, HudConfigMessage::action, ByteBufCodecs.FLOAT, HudConfigMessage::scale,
            ByteBufCodecs.VAR_INT, HudConfigMessage::x, ByteBufCodecs.VAR_INT, HudConfigMessage::y,
            HudConfigMessage::new);

    @Override public Type<HudConfigMessage> type() { return TYPE; }
}
