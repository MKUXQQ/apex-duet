package dev.apexduet.hero;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Collection;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ApexCommands {
    public static void init() {
        HeroModelPreference.init();
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> register(dispatcher));
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var axis = IntegerArgumentType.integer(-HudConfigMessage.MAX_OFFSET, HudConfigMessage.MAX_OFFSET);
        var hud = literal("界面")
                .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.SHOW, 1, 0, 0)))
                .then(literal("缩放").then(argument("倍率", FloatArgumentType.floatArg(
                        HudConfigMessage.MIN_SCALE, HudConfigMessage.MAX_SCALE))
                        .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.SCALE,
                                FloatArgumentType.getFloat(c, "倍率"), 0, 0)))))
                .then(literal("位置").then(argument("横向偏移", axis).then(argument("纵向偏移", axis)
                        .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.POS, 1,
                                IntegerArgumentType.getInteger(c, "横向偏移"), IntegerArgumentType.getInteger(c, "纵向偏移")))))))
                .then(literal("重置").executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.RESET, 1, 0, 0))));
        var heirloom = literal("传家宝").executes(c -> heirloomList(c.getSource(), null));
        for (var weapon : HeroActionCatalog.Weapon.values()) {
            if (!weapon.available()) continue;
            for (String weaponAlias : weaponAliases(weapon)) {
                var weaponNode = literal(weaponAlias)
                        .executes(c -> heirloomList(c.getSource(), weapon));
                for (var action : HeroActionCatalog.Action.values()) {
                    int count = HeroActionCatalog.variants(weapon, action);
                    if (count == 0) continue;
                    for (String actionAlias : actionAliases(action)) {
                        var actionNode = literal(actionAlias)
                                .executes(c -> demoHeirloomAction(c.getSource(), weapon, action, 0))
                        .then(argument("动作编号", IntegerArgumentType.integer(0))
                                        .suggests((c, b) -> {
                                            for (int i = 0; i < count; i++) b.suggest(Integer.toString(i));
                                            return b.buildFuture();
                                        })
                                        .executes(c -> demoHeirloomAction(c.getSource(), weapon, action,
                                                IntegerArgumentType.getInteger(c, "动作编号"))));
                        weaponNode.then(actionNode);
                    }
                }
                heirloom.then(weaponNode);
            }
        }
        var armor = literal("护甲").requires(ApexCommands::canResetArmor)
                .then(literal("重置")
                        .executes(c -> resetAll(c.getSource()))
                        .then(literal("@a").executes(c -> resetAll(c.getSource())))
                        .then(literal("@s").executes(c -> reset(c.getSource(), List.of(c.getSource().getPlayerOrException()))))
                        .then(argument("目标玩家", EntityArgument.players()).executes(c ->
                                reset(c.getSource(), EntityArgument.getPlayers(c, "目标玩家")))));
        var inspect = literal("绝命二重奏检视");
        String[] variants = {"标准", "本恩", "瓶中物", "击杀后瓶中物", "寿司一", "寿司二", "寿司三", "艾许", "探路者", "亡灵"};
        for (int i = 0; i < variants.length; i++) {
            final int style = i;
            inspect.then(literal(variants[i]).executes(c -> {
                var player = c.getSource().getPlayerOrException();
                if (!player.getMainHandItem().is(dev.apexduet.Duet.BLADES)) {
                    c.getSource().sendFailure(Component.translatable("command.apexduet.inspect.hold"));
                    return 0;
                }
                HeroNetwork.tell(player, HeroNetwork.DUET_INSPECT, style);
                return 1;
            }));
        }
        var root = literal("qqapex").executes(c -> commandHelp(c.getSource()))
                .then(hud).then(armor).then(heirloom).then(inspect)
                .then(literal("英雄动作")
                        .then(literal("战术技能").executes(c -> playHeroAction(c.getSource(), HeroModelPreference.ACTION_ABILITY)))
                        .then(literal("终极技能").executes(c -> playHeroAction(c.getSource(), HeroModelPreference.ACTION_ULTIMATE))))
                .then(literal("开启原版英雄模型").executes(c -> setHeroModel(c.getSource(), true,
                        "command.apexduet.model.enabled")))
                .then(literal("使用玩家现有模型").executes(c -> setHeroModel(c.getSource(), false,
                        "command.apexduet.model.player_current")))
                .then(literal("关闭原版英雄模型").executes(c -> setHeroModel(c.getSource(), false,
                        "command.apexduet.model.closed")))
                .then(literal("探路者").executes(c -> selectLegend(c.getSource(), HeroState.PATHFINDER, "探路者")))
                .then(literal("疯玛吉").executes(c -> selectLegend(c.getSource(), HeroState.MAGGIE, "疯玛吉")))
                .then(literal("疯马吉").executes(c -> selectLegend(c.getSource(), HeroState.MAGGIE, "疯玛吉")))
                .then(literal("万蒂奇").executes(c -> selectLegend(c.getSource(), HeroState.VANTAGE, "万蒂奇")))
                .then(literal("动力小子").executes(c -> selectLegend(c.getSource(), HeroState.OCTANE, "动力小子")))
                .then(literal("动力吗").executes(c -> selectLegend(c.getSource(), HeroState.OCTANE, "动力小子")));
        dispatcher.register(root);
    }

    private static int demoHeirloomAction(CommandSourceStack source, HeroActionCatalog.Weapon weapon,
                                          HeroActionCatalog.Action action, int variant)
            throws CommandSyntaxException {
        int count = HeroActionCatalog.variants(weapon, action);
        if (!HeroActionCatalog.validVariant(weapon, action, variant)) {
            source.sendFailure(Component.translatable("command.apexduet.heirloom.variant", variant, count - 1));
            return 0;
        }
        var player = source.getPlayerOrException();
        if (!weapon.matches(player.getMainHandItem())) {
            source.sendFailure(Component.translatable("command.apexduet.heirloom.hold",
                    Component.literal(weaponName(weapon))));
            return 0;
        }
        HeroNetwork.demoAction(player, weapon, action, variant);
        return 1;
    }

    private static int heirloomList(CommandSourceStack source, HeroActionCatalog.Weapon weapon) {
        var message = Component.translatable("command.apexduet.heirloom.usage");
        if (weapon == null) {
            message.append(Component.literal("\n"));
            for (var available : HeroActionCatalog.Weapon.values()) {
                if (!available.available()) continue;
                message.append(weaponLine(available));
            }
        } else {
            message.append(Component.literal("\n")).append(weaponLine(weapon));
        }
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static Component weaponLine(HeroActionCatalog.Weapon weapon) {
        var line = Component.literal("【" + weaponName(weapon) + "】");
        for (var action : HeroActionCatalog.Action.values()) {
            int count = HeroActionCatalog.variants(weapon, action);
            if (count == 0) continue;
            line.append(Component.literal("\n  "))
                    .append(Component.translatable("command.apexduet.heirloom.action." + action.id()))
                    .append(Component.literal("：共 " + count + " 种（编号 0 至 " + (count - 1) + "）"));
        }
        return line.append(Component.literal("\n"));
    }

    private static String weaponName(HeroActionCatalog.Weapon weapon) {
        return switch (weapon) {
            case DUET -> "绝命二重奏";
            case FOX_BLADES -> "稚狐夜刃";
            case GRAND_SLAM -> "棒球棍";
            case BUTTERFLY_KNIFE -> "蝴蝶刀";
            case DORSAL_DAGGER -> "背鳍匕首";
            case RAPTOR_CLAW -> "猛禽之爪";
            case SERPENT_STING -> "巨蛇之刺";
            case WRAITH_KUNAI -> "苦无";
            case PRISM_KUNAI -> "紫阙金琅3.0苦无";
            case GREATSWORD -> "毁灭剑";
            case RAIKIRI -> "镭切";
            case SHADOW_HOOK -> "掠影//2.0影钩";
        };
    }

    private static List<String> weaponAliases(HeroActionCatalog.Weapon weapon) {
        return switch (weapon) {
            case DUET -> List.of(weaponName(weapon), "絕命二重奏");
            case FOX_BLADES -> List.of(weaponName(weapon));
            case GRAND_SLAM, BUTTERFLY_KNIFE, RAPTOR_CLAW, SERPENT_STING -> List.of(weaponName(weapon));
            case DORSAL_DAGGER -> List.of(weaponName(weapon), "背鰭匕首");
            case WRAITH_KUNAI -> List.of(weaponName(weapon), "苦無");
            case PRISM_KUNAI -> List.of(weaponName(weapon), "炫彩苦无", "炫彩苦無", "紫阙金琅苦无");
            case GREATSWORD -> List.of(weaponName(weapon), "毀滅劍");
            case RAIKIRI -> List.of(weaponName(weapon), "鐳切");
            case SHADOW_HOOK -> List.of(weaponName(weapon), "影钩", "影鉤", "掠影2.0");
        };
    }

    private static List<String> actionAliases(HeroActionCatalog.Action action) {
        return switch (action) {
            case DRAW -> List.of("切刀", "拔刀", "出刀");
            case INSPECT -> List.of("检视", "检查", "檢視", "檢查");
            case ATTACK -> List.of("挥砍", "轻击", "攻击");
            case HEAVY -> List.of("重击", "重攻击");
            case SPECIAL -> List.of("特殊", "特殊动作");
            case SPIN -> List.of("转刀", "旋刀");
            case SHEATHE -> List.of("收刀", "入鞘");
            case FIRST_DRAW -> List.of("首次拔刀", "第一次拔刀");
            case KICK -> List.of("踢击", "踢");
        };
    }

    private static int commandHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("command.apexduet.usage"), false);
        return 1;
    }

    private static int playHeroAction(CommandSourceStack source, int action) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!player.isAlive() || player.isSpectator()) {
            source.sendFailure(Component.literal("当前状态无法播放英雄动作。"));
            return 0;
        }
        if (Heroes.state(player).legend() == HeroState.NONE) {
            source.sendFailure(Component.literal("请先手持英雄终端选择英雄。"));
            return 0;
        }
        if (!HeroModelPreference.enabled(player)) {
            source.sendFailure(Component.literal("请先输入 /qqapex 开启原版英雄模型。"));
            return 0;
        }
        HeroModelPreference.recordAction(player, action, player.level().getGameTime());
        source.sendSuccess(() -> Component.literal(action == HeroModelPreference.ACTION_ABILITY
                ? "正在播放当前英雄的战术技能动作。" : "正在播放当前英雄的终极技能动作。"), false);
        return 1;
    }

    private static int setHeroModel(CommandSourceStack source, boolean enabled, String message)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        HeroModelPreference.set(player, enabled);
        String feedback = enabled && Heroes.state(player).legend() == HeroState.NONE
                ? "command.apexduet.model.choose" : message;
        source.sendSuccess(() -> Component.translatable(feedback), false);
        return 1;
    }

    private static int selectLegend(CommandSourceStack source, int id, String name) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!player.isAlive() || player.isSpectator()) {
            source.sendFailure(Component.literal("当前状态无法选择" + name + "。"));
            return 0;
        }
        if (!player.isHolding(HeroItems.TERMINAL)) {
            source.sendFailure(Component.literal("请先手持英雄终端，再执行此命令。"));
            return 0;
        }
        if (Heroes.state(player).legend() == id) {
            source.sendSuccess(() -> Component.literal("当前已选中" + name + "。"), false);
            return 1;
        }
        Heroes.select(player, id);
        source.sendSuccess(() -> Component.literal("已选择" + name + "。"), false);
        return 1;
    }

    private static int hud(CommandSourceStack source, HudConfigMessage message) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!ServerPlayNetworking.canSend(player, HudConfigMessage.TYPE)) {
            source.sendFailure(Component.translatable("command.apexduet.hud.unavailable"));
            return 0;
        }
        ServerPlayNetworking.send(player, message);
        return 1;
    }

    private static boolean canResetArmor(CommandSourceStack source) {
        var player = source.getPlayer();
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                || player != null && source.getServer().isSingleplayerOwner(player.nameAndId());
    }

    private static int resetAll(CommandSourceStack source) {
        return reset(source, source.getServer().getPlayerList().getPlayers());
    }

    private static int reset(CommandSourceStack source, Collection<ServerPlayer> players) {
        players.forEach(Heroes::resetArmor);
        int count = players.size();
        source.sendSuccess(() -> Component.translatable("command.apexduet.armor.reset", count), true);
        return count;
    }

    private ApexCommands() {}
}
