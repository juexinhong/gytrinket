package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.attack_mode.charged_attack.ChargedAttackSweepHandler;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.IConstructEntity;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.UUID;

/**
 * 构造体碰撞穿透事件处理器
 * <p>
 * 玩家的攻击（弹射物和近战）穿透自己的所有构造体。
 * <p>
 * 1. 弹射物穿透：玩家/友方弹射物命中自己的构造体时，取消碰撞事件，弹射物继续飞行
 *    - 在客户端和服务端都取消，避免客户端先显示命中再被服务端纠正的视觉问题
 * 2. 近战穿透：友方挡住准星时，在原有近战距离内寻找后面的目标。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ConstructPenetrationHandler {

    /**
     * 弹射物穿透：玩家/友方弹射物命中自己的构造体时，取消碰撞
     */
    @SubscribeEvent
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult entityHitResult)) return;

        Entity hitEntity = entityHitResult.getEntity();
        if (!isConstruct(hitEntity)) return;

        Entity projectile = event.getEntity();
        if (!(projectile instanceof Projectile proj)) return;
        Entity projOwner = proj.getOwner();

        UUID constructOwnerUUID = getConstructOwnerUUID(hitEntity);
        if (constructOwnerUUID == null) return;

        // 弹射物所有者是构造体所属玩家 → 穿透
        if (projOwner instanceof Player player) {
            if (constructOwnerUUID.equals(player.getUUID())) {
                event.setCanceled(true);
                return;
            }
        }

        // 弹射物所有者是同一玩家的构造体 → 穿透
        if (isConstruct(projOwner)) {
            UUID shooterOwnerUUID = getConstructOwnerUUID(projOwner);
            if (shooterOwnerUUID != null && shooterOwnerUUID.equals(constructOwnerUUID)) {
                event.setCanceled(true);
                return;
            }
        }

        // 弹射物所有者就是被命中的构造体自身 → 穿透
        if (projOwner == hitEntity) {
            event.setCanceled(true);
        }
    }

    /** 普通近战与锁定期间的标记使用同一条射线。攻击锁已在最高优先级取消事件。 */
    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        LivingEntity target = ChargedAttackSweepHandler.livingTarget(event.getTarget());
        if (target == null || !HostileTargetManager.isFriendlyTo(player, target)) return;

        Entity behind = raytracePastAllies(player);
        if (behind != null) {
            event.setCanceled(true);
            player.attack(behind);
        } else if (target instanceof IConstructEntity construct && player.getUUID().equals(construct.getOwnerUUID())) {
            // 保留己方构造体的近战保护，其他友方在没有遮挡目标时仍走原有交互。
            event.setCanceled(true);
        }
    }

    /**
     * 判断实体是否是构造体
     */
    private static boolean isConstruct(Entity entity) {
        return entity instanceof IConstructEntity;
    }

    /**
     * 获取构造体的所有者UUID
     */
    private static UUID getConstructOwnerUUID(Entity construct) {
        if (construct instanceof IConstructEntity constructEntity) {
            return constructEntity.getOwnerUUID();
        }
        return null;
    }

    /** 攻击锁生效前记录意图。这里只标记，不能用 player.attack 递归绕过攻击锁。 */
    public static void markMeleeAttempt(Player player, LivingEntity target) {
        if (HostileTargetManager.isFriendlyTo(player, target)) {
            target = ChargedAttackSweepHandler.livingTarget(raytracePastAllies(player));
        }
        if (target != null) HostileTargetManager.markTarget(player, target);
    }

    /**
     * 从玩家视线方向做射线追踪，排除构造体、驯养生物等友方，遇到实心方块停止。
     * <p>
     * 多体节：体节不注册进 level 实体列表，{@code getEntitiesOfClass(Entity.class)}
     * 只会返回父实体；末影龙父实体 {@code isPickable() == false}（其 16×8 包络不可
     * 选中），重追踪会直接看不到龙。改由 {@link MultipartHitScan} 逐个测体节，
     * 命中体节时返回体节（原版玩家攻击体节正是通过体节 ID 解析、经体节路由伤害）。
     */
    private static Entity raytracePastAllies(Player player) {
        Level level = player.level();
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle();
        double reachDistance = player.entityInteractionRange();
        Vec3 endPos = eyePos.add(lookVec.scale(reachDistance));

        endPos = level.clip(new ClipContext(eyePos, endPos, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getLocation();

        MultipartHitScan.Hit hit = MultipartHitScan.findFirstOnPath(level, eyePos, endPos,
                MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                entity -> {
                    if (entity == player || !entity.isAlive()) {
                        return false;
                    }
                    // 普通实体保留原来的可选中要求；多体节父实体本身不可选中时仍要取体节
                    Entity[] parts = entity.getParts();
                    if (!entity.isPickable() && (parts == null || parts.length == 0)) {
                        return false;
                    }
                    return !entity.isSpectator() && !HostileTargetManager.isFriendlyTo(player, entity);
                });
        return hit == null ? null : hit.hitbox();
    }
}
