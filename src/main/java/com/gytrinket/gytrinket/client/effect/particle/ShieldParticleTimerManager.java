package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.network.packet.ShieldParticlePacket;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/**
 * 延迟出场的粒子队列（护盾粒子一圈里除中心那几颗之外的，会延迟 2/4 刻出现）。
 * <p>
 * 注意：这里的粒子同样带着 {@code burstId}。即使它还没出场，只要同一只实体
 * 已经挨了更新的一下，它一出场就会被判定为"旧圈"并进入让位流程 ——
 * 先播完出现动画，再淡出。
 */
public class ShieldParticleTimerManager {

    private static ShieldParticleTimerManager instance;
    private final List<PendingParticle> pendingParticles = new ArrayList<>();

    private ShieldParticleTimerManager() {}

    public static ShieldParticleTimerManager getInstance() {
        if (instance == null) {
            instance = new ShieldParticleTimerManager();
        }
        return instance;
    }

    public void addPendingParticle(int entityId,
                                   double originOffsetX, double originOffsetY, double originOffsetZ,
                                   double offsetX, double offsetY, double offsetZ,
                                   double dirX, double dirY, double dirZ,
                                   int delayTicks, int burstId) {
        addPendingParticle(new ShieldParticlePacket(entityId, originOffsetX, originOffsetY, originOffsetZ,
                offsetX, offsetY, offsetZ, dirX, dirY, dirZ, delayTicks, burstId), null);
    }

    public void addPendingParticle(ShieldParticlePacket point, Vec3 ringAxis) {
        pendingParticles.add(new PendingParticle(point, ringAxis));
    }

    public void tick() {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        pendingParticles.removeIf(p -> {
            if (p.delayTicks <= 0) {
                // 还没出场就赶上护盾碎了：这批受击粒子直接作废，别在碎壳里再补一圈
                ShieldParticlePacket point = p.point;
                if (!manager.isObsolete(point.entityId(), point.burstId())) {
                    manager.addParticle(point.entityId(), point.originOffsetX(), point.originOffsetY(), point.originOffsetZ(),
                            point.offsetX(), point.offsetY(), point.offsetZ(), point.dirX(), point.dirY(), point.dirZ(),
                            point.burstId(), 0, p.ringAxis);
                }
                return true;
            }
            p.delayTicks--;
            return false;
        });
    }

    /** 丢掉某只实体上比 {@code burstId} 更旧的待出场粒子（护盾破裂时调用） */
    public void dropObsolete(int entityId, int burstId) {
        pendingParticles.removeIf(p -> p.point.entityId() == entityId && p.point.burstId() > 0 && p.point.burstId() < burstId);
    }

    /** 丢掉某只实体的全部待出场粒子（破裂环会重新长一圈，排队中的受击圈没用了） */
    public void dropAllPending(int entityId) {
        pendingParticles.removeIf(p -> p.point.entityId() == entityId);
    }

    public void clear() {
        pendingParticles.clear();
    }

    private static final class PendingParticle {
        final ShieldParticlePacket point;
        final Vec3 ringAxis;
        int delayTicks;

        PendingParticle(ShieldParticlePacket point, Vec3 ringAxis) {
            this.point = point;
            this.ringAxis = ringAxis;
            this.delayTicks = point.delayTicks();
        }
    }
}
