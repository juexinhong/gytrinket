package com.gytrinket.gytrinket.core.level;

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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 光点等级事件处理器
 * <p>
 * 光点经验来源：实体死亡。死亡点 20 格内的存活玩家平分光点经验；若死亡有玩家击杀归属，
 * 击杀者无视距离必定参与平分（与范围玩家是同一人时只结算一次）。
 * <ul>
 *   <li>玩家参与击杀（含弹射物、被驯服生物代杀等以玩家为归属来源的伤害）时，
 *       {@link LivingExperienceDropEvent} 携带最终掉落量（含抢夺等修正），在此结算。</li>
 *   <li>没有玩家击杀归属的死亡（摔死、烧死、生物互殴等）原版不掉落经验、也不会触发
 *       经验事件，改在 {@link LivingDeathEvent} 按生物自身经验奖励补一次范围判定。</li>
 * </ul>
 * 同一次死亡只结算一次；整除余数舍弃，但玩家击杀时保证击杀者至少获得 1 点光点经验。
 * <p>
 * 不计入光点经验的来源（防止刷取）：拾取经验球、附魔瓶、熔炉/钓鱼/繁殖等非实体死亡来源。
 * 例外后门：指令给予的经验（/experience add 或 /xp add）也计入光点经验。
 * 联动来源：FTB 任务（FTB Quests）的「经验 / 经验等级」奖励也计入光点经验，
 * 由 {@link com.gytrinket.gytrinket.compat.FtbQuestsCompat} 在安装 FTB Quests 时接管。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ModLevelEventHandler {

    /** 光点经验分享半径（格）：死亡点该半径内的存活玩家参与平分 */
    public static final double LIGHT_EXP_SHARE_RADIUS = 20.0;

    private ModLevelEventHandler() {}

    /**
     * 服务器启动完成：读取运行时覆盖文件并合并进定义集合。
     * 数据包重载阶段 getCurrentServer() 为 null 会跳过覆盖文件，必须在此处补一次加载，
     * 否则配置面板编辑的内容在重启后会丢失。
     */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        DefsManager.applyOverrides(event.getServer());
    }

    /** 玩家登录时同步光点等级数据到客户端（HUD 提示等需要初始值） */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NetworkHandler.sendModLevelSyncToPlayer(player);
            // 同步运行时定义覆盖层（特殊机制/护盾类型）到客户端，重启后面板与提示保持生效状态
            NetworkHandler.sendDefsOverridesToAllPlayers(player);
            // 登录时单播定义覆盖层+物品属性表，填充客户端 AttributeManager 静态属性表
            // （tooltip 与客户端属性逻辑无需玩家手动打开一次配置界面；客户端主动拉取为主路径）
            com.gytrinket.gytrinket.network.packet.ConfigDefsSyncPayload.sendDefinitionsToPlayer(player);
            NetworkHandler.sendConfigValuesToPlayer(player, false);
            com.gytrinket.gytrinket.core.random_build.RandomBuildManager.clearPlayerData(player.getUUID());
        }
    }

    /**
     * 玩家参与击杀的死亡掉落经验：按最终掉落量（已含抢夺等修正）结算光点经验。
     * <p>
     * 击杀者（经验事件给出的玩家击杀归属，可能是弹射物射手或被驯服生物的 owner）
     * 无视距离限制必定入账；同时死亡点 20 格内的存活玩家也参与平分。
     * 两者是同一人时只结算一次，不会重复领取。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExperienceDrop(LivingExperienceDropEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || event.isCanceled()) {
            return;
        }

        int total = event.getDroppedExperience();
        if (total <= 0) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }

        // 玩家击杀归属：由经验事件给出（与原版经验归属同一口径）
        ServerPlayer killer = event.getAttackingPlayer() instanceof ServerPlayer player ? player : null;
        shareLightPointExp(level, entity.position(), total, killer);
    }

    /**
     * 没有玩家击杀归属的死亡（摔死、烧死、生物互殴等）。
     * <p>
     * 原版 {@code LivingEntity#dropExperience} 只在「有玩家击杀归属」或「始终掉落经验的实体」
     * 时才触发 {@link LivingExperienceDropEvent}，这类死亡原本不会产生任何光点经验。
     * 为了满足「生物死亡就判定 20 格内是否有玩家」，这里按生物自身的经验奖励补一次范围判定。
     * <p>
     * 有玩家击杀归属的死亡不在此处理（交给上面的经验事件用最终掉落量结算），避免同一次死亡发两次；
     * 幼年体、已被标记跳过经验、关闭生物战利品等原版本就不掉经验的情况也保持一致。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        // 玩家死亡由经验事件按原版掉落经验结算，不在这里处理
        if (entity instanceof Player || entity.level().isClientSide() || event.isCanceled()) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        // 有玩家击杀归属：经验事件会用最终掉落量结算，此处跳过以免重复
        if (entity.getKillCredit() instanceof Player) {
            return;
        }
        if (!entity.shouldDropExperience() || entity.wasExperienceConsumed()) {
            return;
        }
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            return;
        }

        // 与 dropExperience 同参：击杀者实体用于装备/魔咒的经验修正
        int total = entity.getExperienceReward(level, event.getSource().getEntity());
        shareLightPointExp(level, entity.position(), total, null);
    }

    /**
     * 平分光点经验。
     * <p>
     * 参与者 = 死亡点 {@value #LIGHT_EXP_SHARE_RADIUS} 格内的存活玩家 ∪ 击杀者（无视距离）。
     * 经验在参与者之间平均分配（整除、余数舍弃），同一玩家只结算一次。
     * 经验总量少于人数导致人均为 0 时，击杀者仍至少入账 1 点，保证「玩家击杀必定获得光点经验」。
     *
     * @param killer 玩家击杀归属，没有则为 null
     */
    private static void shareLightPointExp(ServerLevel level, Vec3 center, int total, @Nullable ServerPlayer killer) {
        if (total <= 0) {
            return;
        }

        double radiusSq = LIGHT_EXP_SHARE_RADIUS * LIGHT_EXP_SHARE_RADIUS;
        List<ServerPlayer> recipients = new ArrayList<>(level.getEntitiesOfClass(
                ServerPlayer.class,
                new AABB(center, center).inflate(LIGHT_EXP_SHARE_RADIUS),
                p -> p.isAlive() && !p.isSpectator() && p.distanceToSqr(center) <= radiusSq
        ));

        // 击杀者无视距离限制：即使不在 20 格内也参与平分，且已在范围内时不会重复领取
        // （不要求存活：同归于尽的击杀也要给击杀者入账，只排除旁观者）
        boolean eligibleKiller = killer != null && killer.level() == level && !killer.isSpectator();
        if (eligibleKiller && !recipients.contains(killer)) {
            recipients.add(killer);
        }
        if (recipients.isEmpty()) {
            return;
        }

        int share = total / recipients.size();
        if (share <= 0) {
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
     * points 给予按点数直接入账；levels 给予按每级所需经验逐级换算后入账。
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
