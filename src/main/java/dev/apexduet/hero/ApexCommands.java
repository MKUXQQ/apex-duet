package dev.apexduet.hero;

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
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            var axis = IntegerArgumentType.integer(-HudConfigMessage.MAX_OFFSET, HudConfigMessage.MAX_OFFSET);
            var hud = literal("hud")
                    .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.SHOW, 1, 0, 0)))
                    .then(literal("scale").then(argument("factor", FloatArgumentType.floatArg(
                            HudConfigMessage.MIN_SCALE, HudConfigMessage.MAX_SCALE))
                            .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.SCALE,
                                    FloatArgumentType.getFloat(c, "factor"), 0, 0)))))
                    .then(literal("pos").then(argument("x", axis).then(argument("y", axis)
                            .executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.POS, 1,
                                    IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "y")))))))
                    .then(literal("reset").executes(c -> hud(c.getSource(), new HudConfigMessage(HudConfigMessage.RESET, 1, 0, 0))));
            var armor = literal("armor").requires(ApexCommands::canResetArmor)
                    .then(literal("reset")
                            .executes(c -> resetAll(c.getSource()))
                            .then(literal("@a").executes(c -> resetAll(c.getSource())))
                            .then(literal("@s").executes(c -> reset(c.getSource(), List.of(c.getSource().getPlayerOrException()))))
                            .then(argument("targets", EntityArgument.players()).executes(c ->
                                    reset(c.getSource(), EntityArgument.getPlayers(c, "targets")))));
            var inspect=literal("inspect");
            String[] variants={"basic","ben","bottle","bottle_on_kill","sushi_1","sushi_2","sushi_3","ash","pathfinder","revenant"};
            for(int i=0;i<variants.length;i++){
                final int style=i;
                inspect.then(literal(variants[i]).executes(c->{
                    var player=c.getSource().getPlayerOrException();
                    if(!player.getMainHandItem().is(dev.apexduet.Duet.BLADES)){
                        c.getSource().sendFailure(Component.translatable("command.apexduet.inspect.hold"));return 0;
                    }
                    HeroNetwork.tell(player,HeroNetwork.DUET_INSPECT,style);return 1;
                }));
            }
            dispatcher.register(literal("qqapex").executes(c -> {
                c.getSource().sendSuccess(() -> Component.translatable("command.apexduet.usage"), false);
                return 1;
            }).then(hud).then(armor).then(inspect));
        });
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
