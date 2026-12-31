package com.gytrinket.gytrinket.core.furnace;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructTypes;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 炉心融解模块特殊效果管理器。
 * <p>
 * 仅在玩家光点核心中持有炉心融解模块时生效：
 * - 构造体每10刻受到 0.8 点构造体自伤（伤害前后重置无敌时间）
 * - 构造体攻击速度独立倍率 = 1.30 + 0.50 × (1 - 当前生命/最大生命)，即满血 +30%、0血 +80%，
 *   对应《新星漂移》burnoutROF 的线性公式（+30% 基础射速与低血量加成在同一个乘区）
 */
@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class FurnaceCoreManager {

    /** 自伤间隔（tick） */
    private static final int SELF_DAMAGE_INTERVAL = 10;
    /** 每次自伤伤害 */
    private static final float SELF_DAMAGE_AMOUNT = 0.8f;
    /** 炉心融解基础攻速倍率：原版 +30% */
    private static final double BASE_ATTACK_SPEED_MULTIPLIER = 1.30;
    /** 随已损失生命值线性增加的最高攻速加成：原版 +50% */
    private static final double MAX_LOW_HP_BONUS = 0.50;
    /** 当前处于炉心融解生效状态的玩家，用于移除模块后清理残留的动态攻速倍率 */
    private static final Set<UUID> ACTIVE_FURNACE_OWNERS = new HashSet<>();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        long gameTime = server.overworld().getGameTime();
        boolean selfDamageTick = gameTime % SELF_DAMAGE_INTERVAL == 0;

        Set<UUID> activeOwners = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!PlayerStoreUtils.hasActiveItem(player, Config::isFurnaceCoreItem)) {
                continue;
            }
            UUID ownerUUID = player.getUUID();
            activeOwners.add(ownerUUID);
            processType(ownerUUID, DroneConstructTypes.DRONE, selfDamageTick);
            processType(ownerUUID, WingmanConstructTypes.WINGMAN, selfDamageTick);
            processType(ownerUUID, SwarmConstructTypes.SWARM, selfDamageTick);
            processType(ownerUUID, TurretConstructTypes.TURRET, selfDamageTick);
            processPortableTurrets(ownerUUID);
        }

        // 玩家移除模块或离线导致效果不再生效时，把构造体动态攻速乘区恢复为 1.0
        for (UUID ownerUUID : new HashSet<>(ACTIVE_FURNACE_OWNERS)) {
            if (!activeOwners.contains(ownerUUID)) {
                resetOwner(ownerUUID);
                ACTIVE_FURNACE_OWNERS.remove(ownerUUID);
            }
        }
        ACTIVE_FURNACE_OWNERS.addAll(activeOwners);
    }

    private static void resetOwner(UUID ownerUUID) {
        resetType(ownerUUID, DroneConstructTypes.DRONE);
        resetType(ownerUUID, WingmanConstructTypes.WINGMAN);
        resetType(ownerUUID, SwarmConstructTypes.SWARM);
        resetType(ownerUUID, TurretConstructTypes.TURRET);
        for (TurretConstructEntity turret : PortableTurretManager.getLivePortableTurrets(ownerUUID)) {
            turret.setLowHpAttackSpeedMultiplier(1.0);
        }
    }

    private static void resetType(UUID ownerUUID, String typeId) {
        Map<UUID, Entity> entities = ConstructManager.getInstance().getActiveConstructEntities(ownerUUID, typeId);
        if (entities == null || entities.isEmpty()) {
            return;
        }
        for (Entity entity : entities.values()) {
            if (entity instanceof AbstractConstructEntity construct) {
                construct.setLowHpAttackSpeedMultiplier(1.0);
            }
        }
    }

    private static void processPortableTurrets(UUID ownerUUID) {
        // 便携炮台可享受炉心融解的攻速独立乘区，但免疫构造体自伤
        for (TurretConstructEntity turret : PortableTurretManager.getLivePortableTurrets(ownerUUID)) {
            turret.setLowHpAttackSpeedMultiplier(computeLowHpAttackSpeedMultiplier(turret));
        }
    }

    /** 原版 burnoutROF：1 + 0.30 + 0.50 × (1 - hull/hullMax)，线性到 0 血，不在 30% 血量处封顶 */
    private static double computeLowHpAttackSpeedMultiplier(net.minecraft.world.entity.LivingEntity construct) {
        float maxHealth = construct.getMaxHealth();
        double ratio = maxHealth > 0 ? Math.max(0.0, Math.min(1.0, construct.getHealth() / maxHealth)) : 1.0;
        return BASE_ATTACK_SPEED_MULTIPLIER + MAX_LOW_HP_BONUS * (1.0 - ratio);
    }

    private static void processType(UUID ownerUUID, String typeId, boolean selfDamageTick) {
        Map<UUID, Entity> entities = ConstructManager.getInstance().getActiveConstructEntities(ownerUUID, typeId);
        if (entities == null || entities.isEmpty()) {
            return;
        }
        for (Entity entity : entities.values()) {
            if (!(entity instanceof AbstractConstructEntity construct) || !construct.isAlive()) {
                continue;
            }

            // 原版线性低血量攻速独立乘区：1.30（满血）→ 1.80（0血）
            construct.setLowHpAttackSpeedMultiplier(computeLowHpAttackSpeedMultiplier(construct));

            // 每10刻构造体自伤
            if (selfDamageTick) {
                construct.invulnerableTime = 0;
                construct.hurt(ModDamageTypes.getConstructSelfDamageSource(construct.getLevel()), SELF_DAMAGE_AMOUNT);
                construct.invulnerableTime = 0;
            }
        }
    }
}
