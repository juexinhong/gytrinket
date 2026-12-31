package com.gytrinket.observer.damage;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dmgchain}（别名 {@code /dmg}）：
 * <pre>
 *   /dmgchain                      打印自己最近 1 条伤害链（和按 I 一样）
 *   /dmgchain last 3               打印最近 3 条
 *   /dmgchain player Alex 2        看别人的（需要 OP）
 *   /dmgchain status               探针状态：逐监听器归因是否生效、钩子自检、目标过滤
 *   /dmgchain clear                清空缓存
 *   /dmgchain on|off               开/关记录
 *   /dmgchain target players|all|none   记录玩家 / 所有活体 / 都不记
 *   /dmgchain verbose on|off       是否把“没改数值”的监听器也列出来
 * </pre>
 */
public final class DamageChainCommand {

    private DamageChainCommand() {
    }

    public static void register(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(build("dmgchain"));
        dispatcher.register(build("dmg"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> build(String name) {
        return Commands.literal(name)
                .executes(context -> printSelf(context.getSource(), 1))
                .then(Commands.literal("last")
                        .executes(context -> printSelf(context.getSource(), 1))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 20))
                                .executes(context -> printSelf(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "count")))))
                .then(Commands.literal("self")
                        .executes(context -> printSelf(context.getSource(), 1)))
                .then(Commands.literal("player")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(context -> printOther(context,
                                        EntityArgument.getPlayer(context, "target"), 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 20))
                                        .executes(context -> printOther(context,
                                                EntityArgument.getPlayer(context, "target"),
                                                IntegerArgumentType.getInteger(context, "count"))))))
                .then(Commands.literal("status")
                        .executes(context -> status(context.getSource())))
                .then(Commands.literal("clear")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> clear(context.getSource())))
                .then(Commands.literal("on")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> toggle(context.getSource(), true)))
                .then(Commands.literal("off")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> toggle(context.getSource(), false)))
                .then(Commands.literal("target")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("players")
                                .executes(context -> target(context.getSource(), DamageChainRecorder.Target.PLAYERS)))
                        .then(Commands.literal("all")
                                .executes(context -> target(context.getSource(), DamageChainRecorder.Target.LIVING)))
                        .then(Commands.literal("none")
                                .executes(context -> target(context.getSource(), DamageChainRecorder.Target.NONE))))
                .then(Commands.literal("verbose")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("on")
                                .executes(context -> verbose(context.getSource(), true)))
                        .then(Commands.literal("off")
                                .executes(context -> verbose(context.getSource(), false))))
                .then(Commands.literal("autolog")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("on")
                                .executes(context -> autoLog(context.getSource(), true)))
                        .then(Commands.literal("off")
                                .executes(context -> autoLog(context.getSource(), false))))
                .then(Commands.literal("listeners")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> listeners(context.getSource())))
                .then(Commands.literal("selftest")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("on")
                                .executes(context -> selfTest(context.getSource(), true)))
                        .then(Commands.literal("off")
                                .executes(context -> selfTest(context.getSource(), false))));
    }

    private static int printSelf(CommandSourceStack source, int count) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            DamageChainRecorder.printLatestAny(source, count);
            return 1;
        }
        DamageChainRecorder.print(source, player.getUUID(), player.getName().getString(), count);
        return 1;
    }

    private static int printOther(CommandContext<CommandSourceStack> context, ServerPlayer target, int count) {
        DamageChainRecorder.print(context.getSource(), target.getUUID(), target.getName().getString(), count);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        for (String line : DamageChainRecorder.statusText().split("\n")) {
            send(source, Component.literal("[伤害链] " + line));
        }
        return 1;
    }

    private static int clear(CommandSourceStack source) {
        DamageChainRecorder.clearAll();
        send(source, Component.literal("[伤害链] 缓存已清空"));
        return 1;
    }

    private static int toggle(CommandSourceStack source, boolean value) {
        DamageProbe.enabled = value;
        send(source, Component.literal("[伤害链] 记录" + (value ? "已开启" : "已关闭")));
        return 1;
    }

    private static int target(CommandSourceStack source, DamageChainRecorder.Target value) {
        DamageChainRecorder.setTarget(value);
        send(source, Component.literal("[伤害链] 记录目标 = " + value.name()));
        return 1;
    }

    private static int verbose(CommandSourceStack source, boolean value) {
        DamageChainRecorder.setVerbose(value);
        send(source, Component.literal("[伤害链] 详细模式 = " + value));
        return 1;
    }

    private static int autoLog(CommandSourceStack source, boolean value) {
        DamageChainRecorder.setAutoLog(value);
        send(source, Component.literal("[伤害链] 自动写日志 = " + value));
        return 1;
    }

    private static int listeners(CommandSourceStack source) {
        BusPatcher.retry();
        for (String line : BusPatcher.listenerReport()) {
            send(source, Component.literal(line));
        }
        return 1;
    }

    private static int selfTest(CommandSourceStack source, boolean value) {
        DamageChainSelfTest.setEnabled(value);
        send(source, Component.literal("[伤害链] 归因自检监听器 = " + value
                + "（打开后打一下非玩家生物，链里应出现 DamageChainSelfTest 改伤害的记录）"));
        return 1;
    }

    private static void send(CommandSourceStack source, Component component) {
        source.sendSuccess(() -> component, false);
    }
}
