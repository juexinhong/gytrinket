package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.damage.ShieldParticleHandler;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 护盾破裂粒子：护盾被打碎的那一下，把冲击点的受击粒子变成"被打飞的一圈"。
 * <p>
 * 触发点有两个，覆盖多实例护盾：
 * <ul>
 *   <li>{@link ShieldBreakEvent}：玩家级破盾（全部护盾值归零）；</li>
 *   <li>{@link ShieldInstanceBreakEvent}：只有某一个实例被打空、其它实例还有值。</li>
 * </ul>
 * 这两个事件由 {@code ShieldManager.afterInstanceMutation} 二选一发出，
 * 同一次实例变更最多一个，所以"多个实例同一刻碎"也只会播一次破裂动画；
 * 客户端另外还有一道 2 刻的同实体去重，兜住同一个 tick 内的多次变更。
 * <p>
 * 视觉上的分工：
 * <ul>
 *   <li>这一次伤害本来也会触发一圈常规受击粒子（{@code ShieldParticleHandler} 优先级更高，
 *       在护盾被扣光之前就跑完了）—— 破裂时客户端会把这圈"刚受击"的粒子现场撤掉，
 *       由破裂环原地接管（同一个位置、同一种六边形，不叠两层）；</li>
 *   <li>破裂环 = 受击圈的时间轴换掉：原地亮起来 → 沿受击轴后退 + 向四周扩散 + 翻滚 → 渐隐。</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ShieldBreakParticleEvent {

    private ShieldBreakParticleEvent() {
    }

    /** 玩家级破盾（全部护盾值归零） */
    @SubscribeEvent
    public static void onShieldBreak(ShieldBreakEvent event) {
        playBreak(event.getPlayer());
    }

    /** 单实例破盾（还有别的实例有护盾值） */
    @SubscribeEvent
    public static void onShieldInstanceBreak(ShieldInstanceBreakEvent event) {
        playBreak(event.getPlayer());
    }

    private static void playBreak(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        // 护盾移植：壳在被保护实体身上，就在那里碎；没有受保护实体就碎在自己身上
        List<LivingEntity> centers;
        if (ShieldTransferManager.isShieldTransferEnabled(serverPlayer.getUUID())) {
            centers = ShieldTransferManager.getProtectedEntities(serverPlayer.getUUID(), serverPlayer.level());
        } else {
            centers = List.of(serverPlayer);
        }
        if (centers.isEmpty()) {
            centers = List.of(serverPlayer);
        }

        // 打碎护盾那一下的方向（受击粒子刚记下的）；没有就退化成视线方向
        double[] impact = ShieldParticleHandler.getLastImpactDir(serverPlayer.getUUID());
        double dirX, dirY, dirZ;
        if (impact != null) {
            dirX = impact[0];
            dirY = impact[1];
            dirZ = impact[2];
        } else {
            var look = serverPlayer.getLookAngle();
            dirX = look.x;
            dirY = look.y;
            dirZ = look.z;
        }

        // 一次破裂 = 一个批次号：客户端靠它把更旧的受击粒子作废
        int burstId = NetworkHandler.nextShieldBurstId();
        int seed = ThreadLocalRandom.current().nextInt();

        // 破壳期间不要再叠待机粒子
        ShieldIdleParticleEvent.resetIdleTimer(serverPlayer.getUUID());

        for (LivingEntity center : centers) {
            if (center == null) {
                continue;
            }
            // 球心与受击粒子同一套取法，破裂环才能和刚刚那圈受击粒子对齐
            double centerX = center.getX();
            double centerY = center.getY() + center.getBbHeight() / 1.5;
            double centerZ = center.getZ();

            NetworkHandler.sendShieldBreakBurst(serverPlayer, center,
                    centerX, centerY, centerZ, dirX, dirY, dirZ, burstId, seed);
        }
    }
}
