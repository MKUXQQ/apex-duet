package dev.apexduet.hero;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;

/** Exercises the registered Chinese command tree and the actual save and observer codecs. */
public final class HeroModelSelectionCheck {
    public static void run() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        ApexCommands.register(dispatcher);
        for (String command : List.of("探路者", "疯玛吉", "疯马吉", "万蒂奇", "动力小子", "动力吗",
                "开启原版英雄模型", "使用玩家现有模型", "关闭原版英雄模型",
                "英雄动作 战术技能", "英雄动作 终极技能", "传家宝 苦无 特殊", "传家宝 稚狐夜刃 检视")) {
            var parsed = dispatcher.parse("qqapex " + command, (CommandSourceStack)null);
            if (parsed.getReader().canRead() || parsed.getContext().getCommand() == null)
                throw new AssertionError("Incomplete Chinese command: " + command);
        }
        for (int hero : List.of(HeroState.PATHFINDER, HeroState.MAGGIE, HeroState.VANTAGE, HeroState.OCTANE)) {
            for (boolean enabled : List.of(true, false)) {
                var value = new HeroModelPreference.Data(enabled, hero,
                        new HeroModelPreference.ActionEvent(hero, HeroModelPreference.ACTION_ABILITY, 123456));
                var saved = HeroModelPreference.Data.CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
                var restored = HeroModelPreference.Data.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
                if (restored.legend() != hero || restored.enabled() != enabled
                        || restored.actionEvent().action() != HeroModelPreference.ACTION_NONE)
                    throw new AssertionError("Saved hero model preference changed: " + saved);
                var buffer = Unpooled.buffer();
                try {
                    HeroModelPreference.Data.STREAM.encode(buffer, value);
                    if (!value.equals(HeroModelPreference.Data.STREAM.decode(buffer)) || buffer.isReadable())
                        throw new AssertionError("Observer did not receive the complete selection and action");
                } finally {
                    buffer.release();
                }
            }
        }
        System.out.println("PASS: Chinese command parsing; four heroes' enabled/disabled saves and observer packets.");
    }

    private HeroModelSelectionCheck() {}
}
