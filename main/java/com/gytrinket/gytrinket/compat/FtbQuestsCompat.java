package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.core.level.ModLevelData;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerXpEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;

/**
 * FTB Quests（FTB 任务）可选联动：任务奖励里的「经验」「经验等级」计入光点经验。
 * <p>
 * FTB Quests 1.19.2 的奖励实现位于 {@code dev.ftb.mods.ftbquests.quest.reward} 包：
 * <ul>
 *   <li>{@code XPReward.claim} 调用 {@code player.giveExperiencePoints(xp)}；</li>
 *   <li>{@code XPLevelsReward.claim} 调用 {@code player.giveExperienceLevels(levels)}。</li>
 * </ul>
 * 两者都会触发 Forge 的 {@link PlayerXpEvent}，但 FTB 并没有提供走 Forge 事件总线的
 * 「奖励已领取」事件：它只有 Architectury 的 {@code ClaimRewardEvent.Pre}，而战利品箱等
 * 自动领取路径会直接调用 {@code Reward#claim} 绕过该事件，因此这里按调用栈归属来源——
 * 只有当经验变动发生在 FTB 奖励类（{@code XP*}）的调用链里时才计入光点经验。
 * <p>
 * 这样既不会把经验球拾取、附魔瓶、熔炉/钓鱼/繁殖等原版经验来源计入光点经验
 * （与 {@link com.gytrinket.gytrinket.core.level.ModLevelEventHandler} 的既有口径一致），
 * 也不会和「指令奖励」重复计数（指令路径由 CommandEvent 那条后门负责）。
 * <p>
 * 安全降级：未安装 FTB Quests 时不注册任何监听、也不做调用栈检查，机制完全静默。
 */
public final class FtbQuestsCompat {

    public static final String FTB_QUESTS_MODID = "ftbquests";

    /** FTB Quests 1.19.2 奖励类型所在包；经验类奖励的类名都以 XP 开头（XPReward / XPLevelsReward） */
    private static final String REWARD_PACKAGE = "dev.ftb.mods.ftbquests.quest.reward.";

    /**
     * 调用栈回溯深度上限。经验事件到 FTB 奖励方法之间只隔着事件总线分发与
     * {@code Player#giveExperiencePoints}/{@code giveExperienceLevels} 几层，40 层足够。
     */
    private static final int MAX_STACK_DEPTH = 40;

    private static final StackWalker STACK_WALKER = StackWalker.getInstance();

    private FtbQuestsCompat() {}

    /**
     * 初始化：仅在 FTB Quests 已加载时注册经验事件监听。
     * 需在 mod 构造阶段调用（与 {@link CuriosCompat#init()} 相同模式）。
     */
    public static void init() {
        if (!ModList.get().isLoaded(FTB_QUESTS_MODID)) {
            return;
        }
        MinecraftForge.EVENT_BUS.register(FtbQuestsCompat.class);
        com.gytrinket.gytrinket.gytrinket.LOGGER.info("FTB Quests detected: quest XP rewards will also grant light point experience");
    }

    /**
     * 经验点数变动：FTB「经验」奖励通过 {@code giveExperiencePoints} 发放。
     * 事件在真正加经验之前触发，按本次要发放的点数计入光点经验；被取消则不计数。
     */
    @SubscribeEvent
    public static void onXpChange(PlayerXpEvent.XpChange event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        int points = event.getAmount();
        if (points <= 0 || !isFtbQuestXpRewardCall()) {
            return;
        }
        ModLevelManager.addUpgradeExp(player.getUUID(), points);
    }

    /**
     * 经验等级变动：FTB「经验等级」奖励通过 {@code giveExperienceLevels} 发放。
     * 按原版升级公式折算成点数（与 {@code /xp add ... levels} 口径一致）；
     * 事件触发时玩家等级尚未改变，所以起始等级取当前值。
     */
    @SubscribeEvent
    public static void onLevelChange(PlayerXpEvent.LevelChange event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        int levels = event.getLevels();
        if (levels <= 0 || !isFtbQuestXpRewardCall()) {
            return;
        }
        ModLevelManager.addUpgradeExp(player.getUUID(), ModLevelData.getXpForLevels(player.experienceLevel, levels));
    }

    /**
     * 当前经验变动是否由 FTB Quests 的经验奖励触发。
     * 事件在服务端同一线程同步派发，FTB 奖励方法一定还在调用栈上。
     */
    private static boolean isFtbQuestXpRewardCall() {
        return STACK_WALKER.walk(frames -> frames
                .limit(MAX_STACK_DEPTH)
                .map(StackWalker.StackFrame::getClassName)
                .anyMatch(FtbQuestsCompat::isFtbQuestXpRewardClass));
    }

    /** 奖励包内以 XP 开头的顶层类（排除匿名/内部类）才算经验奖励 */
    private static boolean isFtbQuestXpRewardClass(String className) {
        if (!className.startsWith(REWARD_PACKAGE)) {
            return false;
        }
        String simpleName = className.substring(REWARD_PACKAGE.length());
        return simpleName.startsWith("XP") && !simpleName.contains("$");
    }
}
