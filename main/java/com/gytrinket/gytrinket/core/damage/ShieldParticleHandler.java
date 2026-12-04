package com.gytrinket.gytrinket.core.damage;

import net.minecraft.world.phys.Vec3;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.event.ShieldIdleParticleEvent;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ShieldParticleHandler implements DamageHandler {

    private static final int PRIORITY = 300;
    private static final long MIN_INTERVAL_MS = 100;
    private static final Map<UUID, Long> lastTriggerTimes = new HashMap<>();

    /** 最近一次受击的冲击方向有效期（毫秒）：护盾破裂时用它定碎片的爆开朝向 */
    private static final long IMPACT_DIR_TTL_MS = 400L;
    private static final Map<UUID, double[]> lastImpactDirs = new HashMap<>();
    private static final Map<UUID, Long> lastImpactTimes = new HashMap<>();

    /**
     * 取该玩家最近一次受击的冲击方向（球心 → 受击点，已归一化）。
     * <p>
     * 破裂事件发生在护盾被扣光之后，和受击粒子是同一次伤害流程里的前后脚，
     * 所以这里拿到的方向就是"打碎护盾的那一下"的方向；超时就返回 null。
     */
    public static double[] getLastImpactDir(UUID playerUUID) {
        Long time = lastImpactTimes.get(playerUUID);
        if (time == null || System.currentTimeMillis() - time > IMPACT_DIR_TTL_MS) {
            return null;
        }
        return lastImpactDirs.get(playerUUID);
    }

    @Override
    public void handle(DamageContext context) {
        Player shieldOwner = context.getShieldOwner();
        if (!(shieldOwner instanceof ServerPlayer)) {
            return;
        }

        ServerPlayer serverPlayer = (ServerPlayer) shieldOwner;
        double currentShield = ShieldManager.getCurrentShield(serverPlayer.getUUID());
        if (currentShield <= 0) {
            return;
        }

        if (context.getAttackedEntity() instanceof Player attackedPlayer) {
            if (!ShieldTransferManager.shouldProtectPlayer(attackedPlayer)) {
                return;
            }
        }

        if (context.isAnySelfDamage()) {
            return;
        }

        UUID playerUUID = serverPlayer.getUUID();
        long currentTime = System.currentTimeMillis();
        Long lastTime = lastTriggerTimes.get(playerUUID);

        if (lastTime != null && currentTime - lastTime < MIN_INTERVAL_MS) {
            return;
        }

        lastTriggerTimes.put(playerUUID, currentTime);

        ShieldIdleParticleEvent.resetIdleTimer(playerUUID);

        generateShieldParticles(serverPlayer, context.getSource(), context.getAttackedEntity());
    }

    private void generateShieldParticles(ServerPlayer shieldOwner, DamageSource source, net.minecraft.world.entity.Entity attackedEntity) {
        // 这一次受击一个编号：客户端靠它判断"新一圈"，让旧圈的粒子（包括还没出场的）让位
        int burstId = NetworkHandler.nextShieldBurstId();

        double originX = attackedEntity.getX();
        double originY = attackedEntity.getY() + attackedEntity.getBbHeight() / 1.5;
        double originZ = attackedEntity.getZ();

        double radius = 1;

        Entity damageSourceEntity = source.getEntity();

        double particleX, particleY, particleZ;
        double dirX, dirY, dirZ;

        if (damageSourceEntity != null) {
            dirX = damageSourceEntity.getX() - originX;
            dirY = damageSourceEntity.getY() + damageSourceEntity.getBbHeight() / 1.5 - originY;
            dirZ = damageSourceEntity.getZ() - originZ;

            double length = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);

            if (length > 0) {
                dirX /= length;
                dirY /= length;
                dirZ /= length;
            } else {
                dirX = attackedEntity.getLookAngle().x;
                dirY = attackedEntity.getLookAngle().y;
                dirZ = attackedEntity.getLookAngle().z;
            }

        } else {
            // 无方向伤害：触发完整的待机粒子流程（侧下方+延迟后侧上方）
            ShieldIdleParticleEvent.triggerIdleParticles(shieldOwner);
            return;
        }

        NetworkHandler.sendShieldRing(attackedEntity, originY - attackedEntity.getY(),
                new Vec3(dirX, dirY, dirZ), burstId, false);

        // 记下这一下的冲击方向：如果正是这一下把护盾打碎了，破裂碎片就从这里炸开
        lastImpactDirs.put(shieldOwner.getUUID(), new double[] {dirX, dirY, dirZ});
        lastImpactTimes.put(shieldOwner.getUUID(), System.currentTimeMillis());

    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}
