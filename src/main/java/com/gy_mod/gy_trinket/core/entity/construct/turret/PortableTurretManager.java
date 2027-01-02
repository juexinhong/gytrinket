package com.gy_mod.gy_trinket.core.entity.construct.turret;

import com.gy_mod.gy_trinket.event.PlayerAttributesCalculatedEvent;
import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 便携炮台独立追踪器。
 * <p>
 * 与 {@link com.gy_mod.gy_trinket.core.entity.construct.ConstructManager} 完全隔离：
 * <ul>
 *   <li>不计入构造体数量与上限；</li>
 *   <li>不会被缔造机身自动/手动销毁；</li>
 *   <li>不会被待机阵列收纳或受阵列模式影响；</li>
 *   <li>仍可实时同步归属玩家的模块属性增益与炮台变种状态（战争机器 / 据点防守）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class PortableTurretManager {

    private static final Map<UUID, Set<TurretConstructEntity>> PORTABLE_TURRETS = new ConcurrentHashMap<>();

    private PortableTurretManager() {}

    /** 损毁当刻解除附近的攻击目标。只清理指向本炮台的记录，不打断其他战斗。 */
    static void releaseAttackers(TurretConstructEntity turret) {
        var level = turret.level();
        if (level.isClientSide) return;
        var area = turret.getBoundingBox().inflate(MobCategory.MONSTER.getDespawnDistance());
        for (Mob mob : level.getEntitiesOfClass(Mob.class, area)) {
            var brain = mob.getBrain();
            boolean locked = mob.getTarget() == turret;
            boolean remembered = brain.isMemoryValue(MemoryModuleType.ATTACK_TARGET, turret);
            if (locked) mob.setTarget(null);
            if (remembered) brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
            if (locked || remembered) mob.getNavigation().stop();
            if (mob.getLastHurtByMob() == turret) mob.setLastHurtByMob(null);
        }
    }

    // 直接 setTarget 的反击或仇恨传播可以绕过原版 canAttack 检查。
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTargetChange(LivingChangeTargetEvent event) {
        if (event.getNewTarget() instanceof TurretConstructEntity turret && turret.isWrecked()) {
            event.setCanceled(true);
        }
    }

    public static void register(TurretConstructEntity turret) {
        if (turret == null || !turret.isPortable() || turret.level().isClientSide) {
            return;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        if (ownerUUID == null) {
            return;
        }
        PORTABLE_TURRETS.computeIfAbsent(ownerUUID, k -> ConcurrentHashMap.newKeySet()).add(turret);
    }

    public static void unregister(TurretConstructEntity turret) {
        if (turret == null) {
            return;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        if (ownerUUID != null) {
            Set<TurretConstructEntity> set = PORTABLE_TURRETS.get(ownerUUID);
            if (set != null) {
                set.remove(turret);
                if (set.isEmpty()) {
                    PORTABLE_TURRETS.remove(ownerUUID, set);
                }
            }
        } else {
            for (Set<TurretConstructEntity> set : PORTABLE_TURRETS.values()) {
                set.remove(turret);
            }
        }
    }

    public static List<TurretConstructEntity> getLivePortableTurrets(UUID ownerUUID) {
        Set<TurretConstructEntity> set = PORTABLE_TURRETS.get(ownerUUID);
        if (set == null || set.isEmpty()) {
            return Collections.emptyList();
        }
        List<TurretConstructEntity> alive = new ArrayList<>();
        set.removeIf(t -> t == null || t.isRemoved() || !t.isPortable());
        for (TurretConstructEntity t : set) {
            if (t.isAlive() && !t.isDeadOrDying()) {
                alive.add(t);
            }
        }
        if (set.isEmpty()) {
            PORTABLE_TURRETS.remove(ownerUUID, set);
        }
        return alive;
    }

    public static void syncVariantFlags(UUID ownerUUID, int flags) {
        for (TurretConstructEntity turret : getLivePortableTurrets(ownerUUID)) {
            turret.setVariantFlags(flags);
        }
    }

    public static void refreshAttributesForOwner(UUID ownerUUID) {
        int variantFlags = TurretVariantManager.getVariantFlags(ownerUUID);
        for (TurretConstructEntity turret : getLivePortableTurrets(ownerUUID)) {
            turret.setVariantFlags(variantFlags);
            turret.refreshConstructAttributes();
        }
    }

    /**
     * 在玩家属性重算完毕后刷新其全部便携炮台的模块增益（优先级 LOW，确保动态属性已写入）。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.affectsConstructs()) return;
        refreshAttributesForOwner(event.getPlayerUUID());
    }

    @SubscribeEvent
    public static void onTurretJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof TurretConstructEntity turret) register(turret);
    }

    @SubscribeEvent
    public static void onTurretLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof TurretConstructEntity turret) unregister(turret);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clearAll();
    }

    public static void clearAll() {
        PORTABLE_TURRETS.clear();
    }
}
