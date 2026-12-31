package com.gytrinket.gytrinket.core.projectile;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.ProjectileScaleMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.PacketDistributor;
import com.gytrinket.gytrinket.network.NetworkHandler;

import java.util.UUID;

/**
 * 弹射物大小管理器
 * <p>
 * 当归属玩家的弹射物加入世界时，读取玩家的 {@code weapon_projectile_size} 属性组
 * （百分比之和），并通过 {@link ProjectileScaleMessage} 同步缩放值到客户端，
 * 渲染时由 {@code EntityRenderDispatcherMixin} 应用 pose 缩放。
 * <p>
 * 注意：缩放<b>仅影响客户端渲染</b>，不改变弹射物碰撞箱——原版弹射物的实体命中
 * 判定是「中心位置线段 vs 目标实体 AABB」（{@code ProjectileUtil.getEntityHitResult}），
 * 弹射物自身碰撞箱不参与精确命中，修改碰撞箱无法改变命中范围。
 * <p>
 * 覆盖范围：所有 {@link Projectile} 及其子类（与弹射物爆炸机制一致）。
 * 发射时把缩放保存在弹射物上，每个观察者开始追踪时收到同一份数据。
 * 客户端缓存在弹射物从世界移除时清理，防止 entityId 复用导致错误缩放。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public class ProjectileSizeManager {

    /** weapon_projectile_size 属性组名（客户端本地推导经此拼接属性名） */
    public static final String SIZE_GROUP = "weapon_projectile_size";

    /** 缩放下限，防止属性负值把模型缩没了 */
    public static final float MIN_SCALE = 0.05F;

    private static final String SCALE_TAG = "gytrinket_projectile_scale";

    /**
     * 计算玩家弹射物缩放值：weapon_projectile_size 组值。
     * <p>
     * 注意：getGroupAttribute 对 PERCENT 组已返回「1 + 组内百分比之和」（PERCENT 终值自带 +1 基数），
     * 即该组值本身就是缩放倍率，不能再叠加 1.0（否则无属性玩家也会 ×2）。
     */
    public static float computeScale(UUID playerUUID) {
        double groupValue = AttributeManager.getGroupAttribute(playerUUID, SIZE_GROUP);
        return (float) Math.max(MIN_SCALE, groupValue);
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }

        if (!(event.getEntity() instanceof Projectile projectile)) {
            return;
        }

        captureScale(projectile);
    }

    private static void captureScale(Projectile projectile) {
        var data = projectile.getPersistentData();
        if (!data.contains(SCALE_TAG) && projectile.getOwner() instanceof ServerPlayer owner) {
            data.putFloat(SCALE_TAG, computeScale(owner.getUUID()));
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer) || !(event.getTarget() instanceof Projectile projectile)) return;
        captureScale(projectile); // Also covers old saves and projectiles whose owner was assigned after spawning.
        var data = projectile.getPersistentData();
        if (!data.contains(SCALE_TAG)) return;
        float scale = data.getFloat(SCALE_TAG);
        if (scale != 1.0F || projectile.getOwner() == viewer) {
            NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> viewer),
                    new ProjectileScaleMessage(projectile.getId(), scale));
        }
    }
}
