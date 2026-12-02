package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

public record VantageState(Charge charge, Scope scope, Scout scout, long tacticalAt, EchoTarget echo,
                           long jumpUntil, long lastShot, float gunShield) {
    public static final int JUMP_WINDOW_TICKS = 22;
    static final VantageState EMPTY = new VantageState(Charge.FULL, Scope.CLOSED, Scout.EMPTY, 0, EchoTarget.NONE, 0, -100, 15);
    static final StreamCodec<ByteBuf, VantageState> STREAM = StreamCodec.composite(
            Charge.STREAM, VantageState::charge, Scope.STREAM, VantageState::scope, Scout.STREAM, VantageState::scout,
            ByteBufCodecs.VAR_LONG, VantageState::tacticalAt, EchoTarget.STREAM, VantageState::echo,
            ByteBufCodecs.VAR_LONG, VantageState::jumpUntil, ByteBufCodecs.VAR_LONG, VantageState::lastShot,
            ByteBufCodecs.FLOAT, VantageState::gunShield, VantageState::new);

    public boolean rifleDrawn() { return scope.rifle; }
    public boolean canted() { return scope.canted; }
    public boolean aiming() { return scope.ads; }
    public int echoId() { return echo.id; }
    public int ammo(long now) { return charge.at(now).rounds; }
    public long nextRound() { return charge.next; }
    public int scannedId() { return scout.id; }
    public int scannedTier() { return scout.tier; }
    public int scannedCount() { return scout.count; }
    public float scannedHealth() { return scout.health; }
    public float scannedShield() { return scout.shield; }
    public float scannedDistance() { return scout.distance; }
    public long scanUntil() { return scout.until; }

    public record EchoTarget(int id, Vec3 position) {
        static final EchoTarget NONE = new EchoTarget(-1, Vec3.ZERO);
        static final StreamCodec<ByteBuf, EchoTarget> STREAM = new StreamCodec<>() {
            @Override public EchoTarget decode(ByteBuf buf) {
                int id = ByteBufCodecs.VAR_INT.decode(buf) - 1;
                return id >= 0 ? new EchoTarget(id, Vec3.STREAM_CODEC.decode(buf)) : NONE;
            }
            @Override public void encode(ByteBuf buf, EchoTarget target) {
                ByteBufCodecs.VAR_INT.encode(buf, target.id + 1);
                if (target.id >= 0) Vec3.STREAM_CODEC.encode(buf, target.position);
            }
        };
    }

    public record Charge(int rounds, long next) {
        static final Charge FULL = new Charge(VantageAbilities.MAX_AMMO, 0);
        static final Codec<Charge> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(0, VantageAbilities.MAX_AMMO).fieldOf("rounds").forGetter(Charge::rounds),
                Codec.LONG.fieldOf("next").forGetter(Charge::next)).apply(i, Charge::new));
        static final StreamCodec<ByteBuf, Charge> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Charge::rounds, ByteBufCodecs.VAR_LONG, Charge::next, Charge::new);
        Charge at(long now) {
            if (rounds >= VantageAbilities.MAX_AMMO) return FULL;
            if (next <= 0) return new Charge(rounds, now + VantageAbilities.ROUND_TICKS);
            if (now < next) return this;
            int elapsed = (int)Math.min(VantageAbilities.MAX_AMMO, 1L + (now - next) / VantageAbilities.ROUND_TICKS);
            return rounds + elapsed >= VantageAbilities.MAX_AMMO ? FULL
                    : new Charge(rounds + elapsed, next + (long)elapsed * VantageAbilities.ROUND_TICKS);
        }
        Charge spend(long now) {
            var c = at(now);
            return c.rounds <= 0 ? c : new Charge(c.rounds - 1, c.next > 0 ? c.next : now + VantageAbilities.ROUND_TICKS);
        }
        Charge reward(long now) {
            var c = at(now);
            return c.rounds + 1 >= VantageAbilities.MAX_AMMO ? FULL : new Charge(c.rounds + 1, c.next);
        }
    }

    public record Scope(boolean rifle, boolean canted, boolean ads) {
        static final Scope CLOSED = new Scope(false, false, false);
        static final StreamCodec<ByteBuf, Scope> STREAM = StreamCodec.composite(ByteBufCodecs.BOOL, Scope::rifle,
                ByteBufCodecs.BOOL, Scope::canted, ByteBufCodecs.BOOL, Scope::ads, Scope::new);
    }

    public record Scout(int id, int tier, int count, float health, float shield, float distance, long until) {
        static final Scout EMPTY = new Scout(-1, 0, 0, 0, 0, 0, 0);
        static final StreamCodec<ByteBuf, Scout> STREAM = StreamCodec.composite(ByteBufCodecs.INT, Scout::id,
                ByteBufCodecs.VAR_INT, Scout::tier, ByteBufCodecs.VAR_INT, Scout::count,
                ByteBufCodecs.FLOAT, Scout::health, ByteBufCodecs.FLOAT, Scout::shield, ByteBufCodecs.FLOAT,
                Scout::distance, ByteBufCodecs.VAR_LONG, Scout::until, Scout::new);
    }
}
