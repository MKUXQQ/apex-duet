package dev.apexduet.hero;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.apexduet.hero.SupplyItem.Kind;
import java.math.BigInteger;
import java.nio.ByteBuffer;

// 2.3.0 save format. These counts are undelivered migration balances, never spendable stock.
record SupplyCounts(BigInteger cells, BigInteger batteries, BigInteger syringes, BigInteger medKits) {
    private static final Codec<BigInteger> COUNT = Codec.BYTE_BUFFER.xmap(buffer -> {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.duplicate().get(bytes);
        return new BigInteger(1, bytes);
    }, value -> ByteBuffer.wrap(value.toByteArray()));
    static final Codec<SupplyCounts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            COUNT.fieldOf("shield_cell").forGetter(SupplyCounts::cells),
            COUNT.fieldOf("shield_battery").forGetter(SupplyCounts::batteries),
            COUNT.fieldOf("syringe").forGetter(SupplyCounts::syringes),
            COUNT.fieldOf("med_kit").forGetter(SupplyCounts::medKits)).apply(instance, SupplyCounts::new));
    boolean empty() {
        return cells.signum() == 0 && batteries.signum() == 0 && syringes.signum() == 0 && medKits.signum() == 0;
    }

    BigInteger get(Kind kind) {
        return switch (kind) {
            case SHIELD_CELL -> cells;
            case SHIELD_BATTERY -> batteries;
            case SYRINGE -> syringes;
            case MED_KIT -> medKits;
        };
    }

    SupplyCounts delivered(Kind kind, int amount) {
        var value = get(kind).subtract(BigInteger.valueOf(amount));
        if (amount < 0 || value.signum() < 0) throw new IllegalArgumentException("Invalid supply migration count");
        return switch (kind) {
            case SHIELD_CELL -> new SupplyCounts(value, batteries, syringes, medKits);
            case SHIELD_BATTERY -> new SupplyCounts(cells, value, syringes, medKits);
            case SYRINGE -> new SupplyCounts(cells, batteries, value, medKits);
            case MED_KIT -> new SupplyCounts(cells, batteries, syringes, value);
        };
    }
}
