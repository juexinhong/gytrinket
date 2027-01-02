package com.gytrinket.gytrinket.core.ignite;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;
/**
 * 点燃系统管理器
 * <p>
 * 功能：
 * 1. 管理所有实体的多个点燃状态
 * 2. 处理点燃伤害（每秒一次）
 * 3. 支持同名点燃叠加控制
 * 4. 每个点燃独立计时和伤害
 * 5. 自动清理完成的点燃
 * <p>
 * 扩展性：
 * - 可通过接口自定义点燃源
 * - 可添加点燃效果修饰器
 * - 可扩展不同类型的点燃伤害
 */
@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class IgniteManager {

    /** 伤害间隔（每20刻造成伤害，即每秒一次） */
    private static final int DAMAGE_INTERVAL = 20;

    /** 实体点燃数据映射（目标UUID -> 点燃数据列表） */
    private static final Map<UUID, List<IgniteData>> ENTITY_IGNITE_DATA = new HashMap<>();
    /** 复用原 HashSet 的结算顺序。伤害回调可能增删目标，只失效引用，不修改正在遍历的快照。 */
    private static Set<UUID> tickTargets;
    /** 点燃伤害施加中窗口（目标UUID -> 施加中的点燃数据），供斩杀解析归属 */
    private static final Map<UUID, IgniteData> IGNITE_APPLYING = new HashMap<>();
    /** 上次处理的游戏刻（用于防止同一刻重复处理） */
    private static long lastProcessedTick = -1;

    /**
     * 对目标施加点燃
     * <p>
     * 使用默认参数
     *
     * @param target 目标
     * @param source 点燃源
     * @param igniteName 点燃名称
     * @param stackable 是否可叠加
     */
    public static void applyIgnite(LivingEntity target, IIgniteSource source, String igniteName, boolean stackable) {
        applyIgnite(target, igniteName, (float)Config.getIgniteDefaultDamage(), source, Config.getIgniteDefaultDuration(), stackable);
    }

    /**
     * 对目标施加点燃
     * <p>
     * 使用自定义参数
     *
     * @param target 目标
     * @param igniteName 点燃名称
     * @param damagePerTick 单次伤害
     * @param source 点燃源
     * @param durationSeconds 持续时间（秒）
     * @param stackable 是否可叠加
     */
    public static void applyIgnite(LivingEntity target, String igniteName, float damagePerTick, IIgniteSource source, int durationSeconds, boolean stackable) {
        int durationTicks = durationSeconds * 20 + 1;
        applyIgniteTicks(target, igniteName, damagePerTick, source, durationTicks, stackable);
    }

    /**
     * 对目标施加点燃（使用游戏刻）
     * @param target 目标
     * @param igniteName 点燃名称
     * @param damagePerTick 单次伤害
     * @param source 点燃源
     * @param durationTicks 持续时间（游戏刻）
     * @param stackable 是否可叠加
     */
    public static void applyIgniteTicks(LivingEntity target, String igniteName, float damagePerTick, IIgniteSource source, int durationTicks, boolean stackable) {
        if (target == null || target.isDeadOrDying()) {
            return;
        }

        UUID targetUUID = target.getUUID();
        long currentTick = target.getLevel().getGameTime();

        List<IgniteData> igniteDataList = getOrCreateIgniteDataList(targetUUID);

        // 不可叠加时，检查是否已有同名点燃，有则不再创建
        if (!stackable) {
            for (IgniteData existing : igniteDataList) {
                if (existing.getIgniteName().equals(igniteName)) return;
            }
        }

        // 可叠加或没有找到同名点燃，创建新的点燃
        IgniteData newIgniteData = new IgniteData(target, igniteName, damagePerTick, source, durationTicks, stackable);
        newIgniteData.startIgnite(currentTick);
        igniteDataList.add(newIgniteData);
    }

    /**
     * 对目标施加或刷新不可叠加的同名点燃（还原《Nova Drift》同源点燃不叠层、重复命中刷新 3 秒持续时间的机制）。
     */
    public static void applyOrRefreshIgnite(LivingEntity target, IIgniteSource source, String igniteName) {
        applyOrRefreshIgnite(target, igniteName, (float) Config.getIgniteDefaultDamage(), source, Config.getIgniteDefaultDuration());
    }

    /**
     * 对目标施加或刷新不可叠加的同名点燃（自定义伤害与秒数）。
     */
    public static void applyOrRefreshIgnite(LivingEntity target, String igniteName, float damagePerTick, IIgniteSource source, int durationSeconds) {
        if (target == null || target.isDeadOrDying()) {
            return;
        }
        int durationTicks = durationSeconds * 20 + 1;
        long currentTick = target.getLevel().getGameTime();
        List<IgniteData> igniteDataList = getOrCreateIgniteDataList(target.getUUID());
        for (IgniteData existing : igniteDataList) {
            if (existing.getIgniteName().equals(igniteName) && existing.isIgniting()) {
                existing.refresh(currentTick, durationTicks, damagePerTick, source);
                return;
            }
        }
        IgniteData newIgniteData = new IgniteData(target, igniteName, damagePerTick, source, durationTicks, false);
        newIgniteData.startIgnite(currentTick);
        igniteDataList.add(newIgniteData);
    }

    /**
     * 获取或创建实体的点燃数据列表
     * @param targetUUID 目标UUID
     * @return 点燃数据列表
     */
    private static List<IgniteData> getOrCreateIgniteDataList(UUID targetUUID) {
        tickTargets = null;
        return ENTITY_IGNITE_DATA.computeIfAbsent(targetUUID, uuid -> new ArrayList<>());
    }

    private static void removeTarget(UUID targetUUID) {
        if (ENTITY_IGNITE_DATA.remove(targetUUID) != null) tickTargets = null;
    }

    /**
     * 获取实体的点燃数据列表
     * @param targetUUID 目标UUID
     * @return 点燃数据列表，如果没有返回空列表
     */
    public static List<IgniteData> getIgniteDataList(UUID targetUUID) {
        return ENTITY_IGNITE_DATA.getOrDefault(targetUUID, Collections.emptyList());
    }

    /**
     * 检查实体是否正在被点燃
     * @param target 目标
     * @return 是否正在点燃
     */
    public static boolean isIgniting(LivingEntity target) {
        if (target == null) {
            return false;
        }
        List<IgniteData> list = getIgniteDataList(target.getUUID());
        return list.stream().anyMatch(IgniteData::isIgniting);
    }

    /**
     * 检查实体是否有指定名称的点燃
     * @param target 目标
     * @param igniteName 点燃名称
     * @return 是否有该名称的点燃
     */
    public static boolean hasIgniteName(LivingEntity target, String igniteName) {
        if (target == null) {
            return false;
        }
        List<IgniteData> list = getIgniteDataList(target.getUUID());
        return list.stream()
            .filter(IgniteData::isIgniting)
            .anyMatch(data -> data.getIgniteName().equals(igniteName));
    }

    /**
     * 清除实体的所有点燃
     * @param target 目标
     */
    public static void clearIgnite(LivingEntity target) {
        if (target != null) {
            removeTarget(target.getUUID());
        }
    }

    /**
     * 清除实体指定名称的点燃
     * @param target 目标
     * @param igniteName 点燃名称
     */
    public static void clearIgniteName(LivingEntity target, String igniteName) {
        if (target == null) {
            return;
        }
        List<IgniteData> list = ENTITY_IGNITE_DATA.get(target.getUUID());
        if (list != null) {
            list.removeIf(data -> data.getIgniteName().equals(igniteName));
            if (list.isEmpty()) {
                removeTarget(target.getUUID());
            }
        }
    }

    /**
     * 服务器刻事件处理（处理所有实体）
     * 使用 ServerTickEvent 而非 LevelTickEvent，避免多维度加载时每维度各触发一次导致计时加速。
     */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        long currentTick = event.getServer().getLevel(net.minecraft.world.level.Level.OVERWORLD).getGameTime();

        // 确保每个游戏刻只处理一次
        if (currentTick == lastProcessedTick) {
            return;
        }
        lastProcessedTick = currentTick;

        if (ENTITY_IGNITE_DATA.isEmpty()) return;
        if (tickTargets == null) tickTargets = new HashSet<>(ENTITY_IGNITE_DATA.keySet());
        for (UUID uuid : tickTargets) {
            processIgniteTick(uuid, currentTick);
        }
    }

    /**
     * 处理点燃刻
     * @param targetUUID 目标UUID
     * @param currentTick 当前游戏刻
     */
    private static void processIgniteTick(UUID targetUUID, long currentTick) {
        List<IgniteData> igniteDataList = ENTITY_IGNITE_DATA.get(targetUUID);
        if (igniteDataList == null || igniteDataList.isEmpty()) {
            return;
        }

        // 获取目标实体
        LivingEntity target = null;
        for (int i = 0; i < igniteDataList.size(); i++) {
            LivingEntity candidate = igniteDataList.get(i).getTarget();
            if (candidate != null && candidate.isAlive()) {
                target = candidate;
                break;
            }
        }

        if (target == null || !target.isAlive()) {
            removeTarget(targetUUID);
            return;
        }

        // 更新所有点燃数据的目标引用
        for (int i = 0; i < igniteDataList.size(); i++) {
            IgniteData data = igniteDataList.get(i);
            if (data.getTarget() != target) data.setTarget(target);
        }

        List<IgniteData> toRemove = null;

        for (IgniteData igniteData : igniteDataList) {
            if (!igniteData.isIgniting()) {
                continue;
            }

            if (igniteData.isComplete(currentTick)) {
                if (toRemove == null) toRemove = new ArrayList<>();
                toRemove.add(igniteData);
                continue;
            }

            // 每DAMAGE_INTERVAL刻造成伤害
            long elapsed = currentTick - igniteData.getStartTick();
            if (elapsed % DAMAGE_INTERVAL == 0) {
                applyIgniteDamage(target, igniteData);
            }
        }

        if (toRemove != null) igniteDataList.removeAll(toRemove);

        if (igniteDataList.isEmpty()) {
            removeTarget(targetUUID);
        }
    }

    /**
     * 应用点燃伤害
     * @param target 目标
     * @param igniteData 点燃数据
     */
    private static void applyIgniteDamage(LivingEntity target, IgniteData igniteData) {
        if (target.getLevel().isClientSide) {
            return;
        }

        float damage = igniteData.getDamagePerTick();

        // 施加时不带攻击者（避免非致死时触发仇恨）：
        // 仅在死亡结算时由 ExecuteDamageHandler 将击杀归属玩家。
        // 施加期间打标记，供 ExecuteDamageHandler 解析点燃归属发起者
        IGNITE_APPLYING.put(target.getUUID(), igniteData);
        try {
            target.invulnerableTime = 0;
            KnockbackManager.withoutKnockback(target.getUUID(),
                    () -> target.hurt(ModDamageTypes.getOnFireDamageSource(target.getLevel(), null), damage));
            target.invulnerableTime = 0;
        } finally {
            IGNITE_APPLYING.remove(target.getUUID());
        }

        spawnIgniteParticles(target);
    }

    /**
     * 获取正在施加的点燃伤害的归属发起者（供斩杀解析归属）
     */
    public static Entity getCurrentIgniteInitiator(LivingEntity target) {
        IgniteData igniteData = IGNITE_APPLYING.get(target.getUUID());
        return igniteData != null ? igniteData.getInitiator() : null;
    }

    /**
     * 在目标位置生成点燃粒子效果
     * @param target 目标实体
     */
    @SuppressWarnings("resource")
    private static void spawnIgniteParticles(LivingEntity target) {
        ServerLevel serverLevel = (ServerLevel) target.getLevel();
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() / 2.0;
        double z = target.getZ();

        serverLevel.sendParticles(ParticleTypes.FLAME, x, y, z, 3, 0.3, 0.3, 0.3, 0.05);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 2, 0.5, 0.5, 0.5, 0.05);
    }

    /**
     * 获取实体的所有点燃数据
     * @param target 目标
     * @return 点燃数据列表
     */
    public static List<IgniteData> getAllIgniteData(LivingEntity target) {
        if (target == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(getIgniteDataList(target.getUUID()));
    }

    /**
     * 清除所有点燃数据
     */
    public static void clearAllIgniteData() {
        ENTITY_IGNITE_DATA.clear();
        tickTargets = null;
    }
}
