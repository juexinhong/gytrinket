package com.gytrinket.gytrinket.core.level;
import com.gytrinket.gytrinket.core.defs.DefsItemOverrides;

import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 光点等级事件处理器
 * 光点经验来自实体死亡，由死亡点 20 格内的存活玩家平分。
 * 有玩家击杀归属时，击杀者也参与结算，并至少获得 1 点经验。
 * 例外后门：指令给予的经验（/experience add 或 /xp add）也计入光点经验。
 * 联动来源：FTB 任务（FTB Quests）的「经验 / 经验等级」奖励也计入光点经验，
 * 由 {@link com.gytrinket.gytrinket.compat.FtbQuestsCompat} 在安装 FTB Quests 时接管。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class ModLevelEventHandler {

    private static final double LIGHT_EXP_SHARE_RADIUS = 20.0;

    private ModLevelEventHandler() {}

    /** 服务端完全启动（数据包已加载）：读取并应用运行时覆盖层 */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        DefsItemOverrides.applyOverrides(server);
    }

    /** 玩家登录时同步光点等级数据与定义数据到客户端（HUD、面板、提示等需要初始值） */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NetworkHandler.sendModLevelSyncToPlayer(player);
            NetworkHandler.sendDefsSyncToPlayer(player);
            NetworkHandler.sendConfigValuesToPlayer(player, false);
            com.gytrinket.gytrinket.core.random_build.RandomBuildManager.clearPlayerData(player.getUUID());
        }
    }

    /**
     * 数据包重载完成（/reload）：重新下发定义同步。
     * 登录时的单玩家同步由 {@link #onPlayerLoggedIn} 负责，这里只处理 getPlayer()==null 的全员重载。
     * 专用服务器客户端不跑数据包重载，需要靠这次同步拿到最新的 item_definitions.values。
     */
    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) {
            return;
        }
        for (ServerPlayer player : event.getPlayerList().getPlayers()) {
            NetworkHandler.sendDefsSyncToPlayer(player);
            NetworkHandler.sendConfigValuesToPlayer(player, false);
        }
    }

    /** Forge 提供经其他模组调整后的掉落经验。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExperienceDrop(LivingExperienceDropEvent event) {
        LivingEntity entity = event.getEntity();
        if (event.isCanceled() || !(entity.level instanceof ServerLevel level)) {
            return;
        }
        ServerPlayer killer = event.getAttackingPlayer() instanceof ServerPlayer player ? player : null;
        shareLightPointExp(level, entity.position(), event.getDroppedExperience(), killer);
    }

    /** 由 dropExperience 的尾部调用，处理原版省略掉落事件的环境死亡。 */
    public static void onDeathWithoutExperienceDrop(LivingEntity entity) {
        if (!(entity.level instanceof ServerLevel level)
                || !entity.shouldDropExperience() || entity.wasExperienceConsumed()
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            return;
        }
        shareLightPointExp(level, entity.position(), entity.getExperienceReward(), null);
    }

    private static void shareLightPointExp(ServerLevel level, Vec3 center, int total, ServerPlayer killer) {
        if (total <= 0) {
            return;
        }
        double radiusSq = LIGHT_EXP_SHARE_RADIUS * LIGHT_EXP_SHARE_RADIUS;
        List<ServerPlayer> recipients = new ArrayList<>(level.getEntitiesOfClass(
                ServerPlayer.class,
                new AABB(center, center).inflate(LIGHT_EXP_SHARE_RADIUS),
                player -> player.isAlive() && !player.isSpectator() && player.distanceToSqr(center) <= radiusSq));
        boolean eligibleKiller = killer != null && killer.level == level && !killer.isSpectator();
        if (eligibleKiller && !recipients.contains(killer)) {
            recipients.add(killer);
        }
        if (recipients.isEmpty()) {
            return;
        }
        int share = total / recipients.size();
        if (share == 0) {
            if (eligibleKiller) {
                ModLevelManager.addUpgradeExp(killer.getUUID(), 1);
            }
            return;
        }
        for (ServerPlayer player : recipients) {
            ModLevelManager.addUpgradeExp(player.getUUID(), share);
        }
    }

    /**
     * 后门：指令给予的经验也计入光点经验。
     * 匹配 /experience add 与 /xp add 指令（含数据包函数内调用）：
     * points 给予按点数直接入账；levels 给予按每级升级所需经验逐级换算后入账。
     * <p>
     * 注意：1.19.2/1.20.1/1.21.1 的 `/xp` 都是 Brigadier 的 {@code redirect} 到
     * `experience`，原始 ParseResults 只会记录 redirect 节点（nodes=[xp]），
     * 不包含 add/targets/amount；直接读 ctx 会静默失败。因此当节点不完整时，
     * 把首词换成规范名 `experience` 重新解析一次，两个别名共用同一套参数读取。
     */
    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        if (event.isCanceled()) {
            return;
        }
        try {
            ParseResults<CommandSourceStack> parse = event.getParseResults();
            CommandSourceStack source = parse.getContext().getSource();
            String raw = parse.getReader().getString().trim();
            if (raw.startsWith("/")) {
                raw = raw.substring(1);
            }

            // 1) 常规路径：/experience add ...（以及 /execute run experience add ... 这类嵌套）
            CommandContext<CommandSourceStack> ctx = parse.getContext().build(raw);
            List<String> literals = nodeNames(ctx);
            if (literals.contains("add")
                    && (literals.contains("experience") || literals.contains("xp"))) {
                applyAddCommand(ctx, literals);
                return;
            }

            // 2) 别名路径：/xp 是 redirect，parse 只记录到 [xp]，需要换成 experience 再解析
            int space = raw.indexOf(' ');
            String head = space < 0 ? raw : raw.substring(0, space);
            if (!"xp".equals(head) && !"experience".equals(head)) {
                return;
            }
            String canonical = "experience" + (space < 0 ? "" : raw.substring(space));
            CommandDispatcher<CommandSourceStack> dispatcher = source.getServer().getCommands().getDispatcher();
            ParseResults<CommandSourceStack> resolved = dispatcher.parse(canonical, source);
            CommandContext<CommandSourceStack> resolvedCtx = resolved.getContext().build(canonical);
            List<String> resolvedNames = nodeNames(resolvedCtx);
            if (!resolvedNames.contains("add")) {
                return;
            }
            applyAddCommand(resolvedCtx, resolvedNames);
        } catch (Exception ignored) {
            // 参数缺失或类型不符时静默忽略，不影响指令本身执行
        }
    }

    private static List<String> nodeNames(CommandContext<CommandSourceStack> ctx) {
        return ctx.getNodes().stream()
                .map(node -> node.getNode().getName())
                .toList();
    }

    private static void applyAddCommand(CommandContext<CommandSourceStack> ctx, List<String> literals)
            throws CommandSyntaxException {
        boolean levels = literals.contains("levels");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        if (amount <= 0) {
            return;
        }
        for (ServerPlayer player : EntityArgument.getPlayers(ctx, "targets")) {
            int points = levels ? ModLevelData.getXpForLevels(player.experienceLevel, amount) : amount;
            if (points > 0) {
                ModLevelManager.addUpgradeExp(player.getUUID(), points);
            }
        }
    }
}
