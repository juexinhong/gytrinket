package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;
import com.gytrinket.gytrinket.core.defs.DefsQueries;

import com.gytrinket.gytrinket.core.damage.DamageSourcesCompat;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.entity.construct.IConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.ignite.IIgniteSource;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;

/**
 * 自毁装置行为
 * <p>
 * 当构造体被摧毁时产生爆炸。
 * 对齐《新星漂移》自毁装置并按项目缩放口径折算：
 * 伤害 = 1.2 + 最大生命值 × 0.15 × 爆炸伤害乘区；
 * 半径 = 1.4 + sqrt(最大生命值 × 0.02) × 爆炸半径乘区。
 * <p>
 * 兼容性：
 * - 宽限协议触发时，死亡判定失效，不触发自毁装置
 * - 最终指令触发时，死亡判定失效，不触发自毁装置
 * - 最终指令的自爆视为死亡判定，可以触发自毁装置
 * <p>
 * 与宽限协议和最终指令不同，自毁装置适用于所有构造体（不限于无人机）。
 */
public class SelfDestructBehavior implements IDroneSpecialBehavior {

    @Override
    public String getId() {
        return "self_destruct";
    }

    @Override
    public Set<String> getRequiredTags() {
        return Set.of();
    }

    @Override
    public int getPriority() {
        return 100;
    }

    /**
     * 自毁装置不阻止死亡，让死亡正常发生
     */
    @Override
    public boolean tryPreventDeath(DroneConstructEntity drone, DamageSource source) {
        return false;
    }

    /**
     * 当构造体实际死亡时触发自毁爆炸
     * 注意：如果宽限协议或最终指令阻止了死亡，die()方法会提前返回，
     * onDeath()不会被调用，因此自毁装置不会触发。
     */
    @Override
    public void onDeath(DroneConstructEntity drone, DamageSource source) {
        // 基类 AbstractConstructEntity.triggerSelfDestructIfAvailable() 已处理
    }

    /**
     * 执行自毁爆炸
     * 此方法也可由最终指令的explodeAndRemove()调用，
     * 使最终指令的自爆也能触发自毁装置。
     */
    public static void triggerSelfDestructExplosion(DroneConstructEntity drone) {
        triggerSelfDestructExplosion((LivingEntity) drone);
    }

    /**
     * 执行自毁爆炸（通用版本，适用于所有构造体）
     */
    public static void triggerSelfDestructExplosion(LivingEntity construct) {
        if (construct.getLevel().isClientSide) return;

        float maxHealth = construct.getMaxHealth();
        UUID ownerUUID = construct instanceof IConstructEntity cEntity ? cEntity.getOwnerUUID() : null;
        var server = construct.getLevel().getServer();
        double baseDamage = DefsQueries.resolveMechanicValue(server, ownerUUID,
                "self_destruct_items", "base_damage", MechanicValueDefs.defaultValueOf("self_destruct_items", "base_damage", 1.2));
        double baseRadius = DefsQueries.resolveMechanicValue(server, ownerUUID,
                "self_destruct_items", "base_radius", MechanicValueDefs.defaultValueOf("self_destruct_items", "base_radius", 1.4));
        double damagePerHealth = Config.SELF_DESTRUCT_DAMAGE_PER_MAX_HEALTH.get();
        double radiusScale = Config.SELF_DESTRUCT_RADIUS_SCALE.get();

        Vec3 pos = construct.position();

        Entity owner = ownerUUID != null ? construct.getLevel().getPlayerByUUID(ownerUUID) : null;
        Player playerOwner = owner instanceof Player p ? p : null;

        // 原版 multBlastDamage / blastRadiusGlobal 只作用于机体值/开方项，基础伤害与基础半径不吃乘区。
        // 这里自行计算最终值，并携带 PREPROCESSED 标记让爆炸管理器跳过统一增幅。
        double explosionDamageMultiplier = playerOwner != null
                ? AttributeManager.getGroupAttribute(playerOwner.getUUID(), "explosion_damage") : 1.0;
        double explosionRadiusMultiplier = playerOwner != null
                ? AttributeManager.getGroupAttribute(playerOwner.getUUID(), "explosion_radius") : 1.0;
        float damage = (float) (baseDamage + maxHealth * damagePerHealth * explosionDamageMultiplier);
        double radius = baseRadius + Math.sqrt(Math.max(0.0, maxHealth) * radiusScale) * explosionRadiusMultiplier;
        DamageSource damageSource = DamageSourcesCompat.explosion(construct, owner);

        SimulatedExplosion.execute(
                construct.getLevel(),
                pos,
                radius,
                damage,
                damageSource,
                entity -> entity != construct && entity.isAlive()
                        && !(entity instanceof Player)
                        && entity instanceof net.minecraft.world.entity.Mob
                        && HostileTargetManager.shouldAttackPlayer(entity, playerOwner),
                true,
                playerOwner,
                -1.0,
                "simulated_explosion",
                Set.of(SimulatedExplosion.ExplosionMarker.PREPROCESSED)
        );

        // 炉心融解模块：自毁命中时附加标准点燃（默认 1.2/秒、3 秒；同名刷新、不再额外结算一份 BurnManager 等额灼烧）
        if (playerOwner != null && PlayerStoreUtils.hasActiveItem(playerOwner, Config::isFurnaceCoreItem)) {
            IIgniteSource igniteSource = new IIgniteSource.DefaultIgniteSource(playerOwner);

            AABB aabb = new AABB(
                    pos.x - radius, pos.y - radius, pos.z - radius,
                    pos.x + radius, pos.y + radius, pos.z + radius
            );
            // 多体节：体节不注册进 level 实体列表，只查父实体会漏掉伸出的身体节段；
            // 点燃按生物结算，每个父实体只记一次
            for (MultipartHitScan.Hit hit : MultipartHitScan.collectInRegion(
                    construct.getLevel(), aabb, pos,
                    entity -> entity != construct && entity.isAlive() && !(entity instanceof Player)
                            && entity instanceof Mob
                            && HostileTargetManager.shouldAttackPlayer(entity, playerOwner),
                    box -> box.getCenter().distanceTo(pos) <= radius,
                    false)) {
                LivingEntity entity = hit.target();
                // 同源点燃刷新持续时间，不叠层；原版默认点燃为 120/秒、3 秒，按 1/100 缩放为 1.2/秒、3 秒
                IgniteManager.applyOrRefreshIgnite(entity, igniteSource, "self_destruct");
            }
        }
    }

    /**
     * 检查玩家光点核心中是否有自毁装置所需物品
     */
    public static boolean hasRequiredItems(DroneConstructEntity drone) {
        return hasRequiredItems((LivingEntity) drone);
    }

    /**
     * 检查玩家是否装备了声明「自毁装置」特殊机制的物品（数据驱动/覆盖层优先）
     */
    public static boolean hasRequiredItems(LivingEntity construct) {
        UUID ownerUUID = construct instanceof IConstructEntity cEntity ? cEntity.getOwnerUUID() : null;
        if (ownerUUID == null) {
            return false;
        }
        MinecraftServer server = construct.getLevel().getServer();
        if (server == null) {
            return false;
        }
        return DefsQueries.playerHasEquippedMechanic(server, ownerUUID, "self_destruct_items");
    }
}

