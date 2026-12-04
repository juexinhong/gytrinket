package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 无敌标记管理器
 * <p>
 * 替代原生的 setInvulnerable(true) 机制，使用自定义标记来阻止伤害。
 * 原生无敌状态会导致敌对生物丢失仇恨，而标记系统通过取消攻击事件来实现相同效果，
 * 不会影响AI目标选择。
 * </p>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class InvincibilityMarkerManager {

    /** 实体无敌标记映射：实体UUID -> 剩余刻数 */
    private static final Map<UUID, Integer> MARKER_DATA = new HashMap<>();

    /**
     * 判断伤害类型是否不受护盾受击无敌标记阻挡。
     */
    public static boolean bypassesInvincibilityMarker(@Nullable ResourceKey<DamageType> damageTypeKey) {
        return damageTypeKey == ModDamageTypes.CONSTRUCT_SELF_DAMAGE;
    }

    /**
     * 监听攻击事件（最高优先级）
     * <p>
     * 当被攻击实体拥有无敌标记时，取消攻击事件（构造体自伤等必须穿透护盾的伤害源除外）。
     * </p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingAttack(LivingIncomingDamageEvent event) {
        if (bypassesInvincibilityMarker(event.getSource().typeHolder().unwrapKey().orElse(null))) {
            return;
        }
        if (hasMarker(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /**
     * 监听服务端刻事件
     * <p>
     * 每刻更新所有标记的剩余时间，到期自动移除。
     * 使用 ServerTickEvent 而非 LevelTickEvent，避免多维度下每维度各递减一次
     * 导致无敌时间缩短为 1/N（N为已加载维度数量）。
     * </p>
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (MARKER_DATA.isEmpty()) {
            return;
        }

        MARKER_DATA.entrySet().removeIf(entry -> {
            int remaining = entry.getValue() - 1;
            if (remaining <= 0) {
                return true;
            }
            entry.setValue(remaining);
            return false;
        });
    }

    /**
     * 为实体添加无敌标记
     * @param entity 目标实体
     * @param ticks 持续时间（刻）
     */
    public static void addMarker(LivingEntity entity, int ticks) {
        if (entity == null || ticks <= 0) {
            return;
        }
        MARKER_DATA.put(entity.getUUID(), ticks);
    }

    /**
     * 检查实体是否拥有无敌标记
     * @param entity 目标实体
     * @return 是否拥有标记
     */
    public static boolean hasMarker(LivingEntity entity) {
        return entity != null && MARKER_DATA.containsKey(entity.getUUID());
    }

    /**
     * 移除实体的无敌标记
     * @param entity 目标实体
     */
    public static void removeMarker(LivingEntity entity) {
        if (entity != null) {
            MARKER_DATA.remove(entity.getUUID());
        }
    }
}
