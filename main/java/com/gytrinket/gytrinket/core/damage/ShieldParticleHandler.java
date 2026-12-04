package com.gytrinket.gytrinket.core.damage;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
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

@EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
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
        if (!(shieldOwner instanceof ServerPlayer serverPlayer)) return;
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
        LivingEntity target = context.getAttackedEntity();
        Vec3 direction = impactDirection(target, context.getSource());
        if (direction != null) {
            lastImpactDirs.put(playerUUID, new double[]{direction.x, direction.y, direction.z});
            lastImpactTimes.put(playerUUID, System.currentTimeMillis());
        } else {
            lastImpactDirs.remove(playerUUID);
            lastImpactTimes.remove(playerUUID);
        }
        long currentTime = System.currentTimeMillis();
        Long lastTime = lastTriggerTimes.get(playerUUID);
        
        if (lastTime != null && currentTime - lastTime < MIN_INTERVAL_MS) {
            return;
        }
        
        lastTriggerTimes.put(playerUUID, currentTime);
        
        ShieldIdleParticleEvent.resetIdleTimer(playerUUID);
        
        if (direction == null) {
            ShieldIdleParticleEvent.triggerIdleParticles(serverPlayer);
        } else {
            NetworkHandler.sendShieldRing(target, target.getBbHeight() / 1.5, direction,
                    NetworkHandler.nextShieldBurstId(), false);
        }
    }

    private static Vec3 impactDirection(LivingEntity target, DamageSource source) {
        Entity attacker = source.getEntity();
        Vec3 center = target.position().add(0, target.getBbHeight() / 1.5, 0);
        Vec3 origin = source.getSourcePosition();
        if (source.getDirectEntity() == attacker && attacker != null) {
            origin = attacker.position().add(0, attacker.getBbHeight() / 1.5, 0);
        }
        if (origin == null) return null;
        Vec3 delta = origin.subtract(center);
        if (source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile
                && projectile.getDeltaMovement().lengthSqr() > 1.0e-8) {
            return projectile.getDeltaMovement().normalize().scale(-1);
        }
        return delta.lengthSqr() < 1.0e-8 ? target.getLookAngle() : delta.normalize();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        lastTriggerTimes.remove(player.getUUID());
        lastImpactTimes.remove(player.getUUID());
        lastImpactDirs.remove(player.getUUID());
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}