package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import com.gytrinket.gytrinket.core.vulnerability.VulnerabilityApplyEvent;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.NetworkHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStoppingEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 无人机光束炮服务端管理器（无实体实现）
 * <p>
 * 列队阵列无人机发射固定光束炮时，不再生成 {@code Entity}，而是由此管理器维护
 * 短促高冲击的矩形光束判定生命周期并向附近客户端广播代码特效同步包。
 * <ul>
 *   <li>伤害构成不变：总伤害拆分为两段各 50% 的伤害施加（保留体节倍率与无敌帧清除、清零击退及指挥官易伤）；</li>
 *   <li>伤害归属不变：施加时攻击者恒为无人机本体（{@code mobAttack(drone)}），未斩杀时归属无人机；
 *       致死时由 {@link com.gytrinket.gytrinket.core.damage.ExecuteDamageHandler} 将死亡归属玩家。</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class DroneBeamManager {
    /** 光束炮持续时间（6 刻 = 0.30s，短促凌厉以强化瞬发冲击力） */
    public static final int BEAM_LIFETIME = 6;
    public static final double BEAM_LENGTH = 15.0D;
    public static final double BEAM_WIDTH = 0.2D;
    public static final double BEAM_HEIGHT = 0.2D;

    private static final List<ActiveBeam> ACTIVE_BEAMS = new ArrayList<>();

    private DroneBeamManager() {}

    /**
     * 发射一道无人机光束炮：播放音效、广播客户端体积特效，并启动短促矩形判定窗口。
     */
    public static void fireBeam(ServerLevel level, DroneConstructEntity shooter,
                                Vec3 startPos, Vec3 direction, float damage, UUID ownerUUID) {
        Vec3 dir = direction.lengthSqr() > 1.0E-8 ? direction.normalize() : new Vec3(0.0D, 0.0D, 1.0D);

        level.playSound(null, startPos.x, startPos.y, startPos.z,
                SoundEvents.SHULKER_SHOOT, SoundSource.NEUTRAL, 1.0F, 1.0F);

        boolean isCommander = shooter != null && shooter.isCommanderDrone();
        NetworkHandler.sendDroneBeamToAll(level, startPos, dir, (float) BEAM_LENGTH, BEAM_LIFETIME, isCommander);

        ActiveBeam beam = new ActiveBeam(level, shooter, ownerUUID, startPos, dir, damage, BEAM_LIFETIME);
        // 发射当刻立即执行首轮判定，并在剩余刻内继续检测（每目标仅命中一次）
        beam.checkCollision();
        beam.remainingTicks--;
        if (beam.remainingTicks > 0) {
            ACTIVE_BEAMS.add(beam);
        }
    }

    /**
     * 每服务端刻驱动所有存活光束的碰撞判定并清理过期光束。
     */
    public static void tick() {
        if (ACTIVE_BEAMS.isEmpty()) {
            return;
        }
        // 顺序压实，避免同一刻到期的光束逐条删除时反复搬动整个数组。
        int size = ACTIVE_BEAMS.size();
        int kept = 0;
        for (int i = 0; i < size; i++) {
            ActiveBeam beam = ACTIVE_BEAMS.get(i);
            if (beam.remainingTicks <= 0 || beam.level.getServer() == null) continue;
            beam.checkCollision();
            if (--beam.remainingTicks > 0) ACTIVE_BEAMS.set(kept++, beam);
        }
        if (kept < size) ACTIVE_BEAMS.subList(kept, size).clear();
    }

    public static void clear() {
        ACTIVE_BEAMS.clear();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clear();
    }

    private static final class ActiveBeam {
        final ServerLevel level;
        final Entity shooter;
        final UUID ownerUUID;
        final Vec3 start;
        final BeamGeometry geometry;
        final AABB searchBounds;
        final float damage;
        final Set<UUID> hitTargets = new HashSet<>();
        int remainingTicks;

        ActiveBeam(ServerLevel level, Entity shooter, UUID ownerUUID,
                   Vec3 start, Vec3 direction, float damage, int lifetime) {
            this.level = level;
            this.shooter = shooter;
            this.ownerUUID = ownerUUID;
            this.start = start;
            Vec3 end = start.add(direction.scale(BEAM_LENGTH));
            this.geometry = new BeamGeometry(start, end);
            this.searchBounds = new AABB(start, end).inflate(Math.max(BEAM_WIDTH, BEAM_HEIGHT) + 2.0D);
            this.damage = damage;
            this.remainingTicks = lifetime;
        }

        void checkCollision() {
            // 多体节：逐个测体节碰撞箱（光束瞄准命中，父实体包络需可选中）
            List<MultipartHitScan.Hit> hits = ConstructShotBatch.salvo(level).beamHits(
                    searchBounds, start, e -> e instanceof LivingEntity living && canHitEntity(living),
                    geometry::intersects);
            for (MultipartHitScan.Hit hit : hits) {
                LivingEntity target = hit.target();

                Entity hitbox = hit.hitbox();
                Entity realAttacker = this.shooter;

                float totalDamage = this.damage;
                float projectileDamage = totalDamage * 0.5F;
                float fireDamage = totalDamage * 0.5F;

                // 施加时攻击者恒为无人机本体（避免非致死时对玩家触发仇恨）：
                // 仅在死亡结算时由 ExecuteDamageHandler 将击杀归属玩家。
                DamageSource projectileDamageSource;
                DamageSource fireDamageSource;
                if (realAttacker instanceof LivingEntity livingAttacker) {
                    projectileDamageSource = DamageSource.mobAttack(livingAttacker);
                    fireDamageSource = DamageSource.mobAttack(livingAttacker);
                } else {
                    projectileDamageSource = DamageSource.indirectMagic(realAttacker, realAttacker);
                    fireDamageSource = DamageSource.indirectMagic(realAttacker, realAttacker);
                }

                target.invulnerableTime = 0;
                // 命中体节时由体节自身结算，保留各模组的体节倍率
                hitbox.hurt(projectileDamageSource, projectileDamage);
                target.invulnerableTime = 0;
                hitbox.hurt(fireDamageSource, fireDamage);

                if (realAttacker instanceof DroneConstructEntity droneShooter && droneShooter.isCommanderDrone()) {
                    com.gytrinket.gytrinket.bootstrap.GyBuses.INTERNAL.post(
                            new VulnerabilityApplyEvent(
                                    "commander", Config.COMMANDER_VULNERABILITY.get().floatValue(), target, true
                            )
                    );
                }

                target.invulnerableTime = 0;
                target.setDeltaMovement(0, 0, 0);

                hitTargets.add(target.getUUID());
            }
        }

        private boolean canHitEntity(LivingEntity entity) {
            // 普通实体先按光束外包盒排除，体节可能远离父盒，仍走完整判定。
            Entity[] parts = entity.getParts();
            if ((parts == null || parts.length == 0) && !geometry.overlaps(entity.getBoundingBox())) return false;
            if (entity == this.shooter || hitTargets.contains(entity.getUUID())) {
                return false;
            }
            if (entity instanceof Player player && this.ownerUUID != null && player.getUUID().equals(this.ownerUUID)) {
                return false;
            }
            if (entity instanceof DroneConstructEntity droneEntity) {
                if (droneEntity.getOwnerUUID() != null && droneEntity.getOwnerUUID().equals(this.ownerUUID)) {
                    return false;
                }
            }
            if (entity instanceof TamableAnimal tamableAnimal) {
                if (tamableAnimal.getOwner() instanceof Player petOwner && petOwner.getUUID().equals(this.ownerUUID)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * 矩形光束碰撞判定：12 条棱边与 AABB 相交，或 AABB 中心位于光束矩形柱内。
     */
    public static boolean isHitByRectangularBeam(Vec3 beamStart, Vec3 beamEnd, AABB entityAABB) {
        return new BeamGeometry(beamStart, beamEnd).intersects(entityAABB);
    }

    private static final class BeamGeometry {
        private final Vec3 start;
        private final Vec3 forward;
        private final Vec3 right;
        private final Vec3 up;
        private final double length;
        private final AABB bounds;
        private final Vec3[] corners = new Vec3[8];

        BeamGeometry(Vec3 start, Vec3 end) {
            this.start = start;
            Vec3 direction = end.subtract(start);
            this.length = direction.length();
            this.forward = direction.normalize();
            this.right = Math.abs(forward.y) > 0.999D
                    ? new Vec3(1.0D, 0.0D, 0.0D)
                    : new Vec3(-forward.z, 0.0D, forward.x).normalize();
            this.up = forward.cross(right).normalize();
            Vec3 halfWidth = right.scale(BEAM_WIDTH / 2.0D);
            Vec3 halfHeight = up.scale(BEAM_HEIGHT / 2.0D);
            double x = Math.abs(halfWidth.x) + Math.abs(halfHeight.x);
            double y = Math.abs(halfWidth.y) + Math.abs(halfHeight.y);
            double z = Math.abs(halfWidth.z) + Math.abs(halfHeight.z);
            this.bounds = new AABB(start, end).inflate(x, y, z);
            for (int i = 0; i < corners.length; i++) {
                Vec3 center = (i & 4) == 0 ? start : end;
                Vec3 topOrBottom = (i & 2) == 0 ? center.subtract(halfHeight) : center.add(halfHeight);
                corners[i] = (i & 1) == 0 ? topOrBottom.subtract(halfWidth) : topOrBottom.add(halfWidth);
            }
        }

        boolean overlaps(AABB box) {
            return box.maxX >= bounds.minX && box.minX <= bounds.maxX
                    && box.maxY >= bounds.minY && box.minY <= bounds.maxY
                    && box.maxZ >= bounds.minZ && box.minZ <= bounds.maxZ;
        }

        boolean intersects(AABB box) {
            if (!overlaps(box)) return false;
            double x = (box.minX + box.maxX) * 0.5D - start.x;
            double y = (box.minY + box.maxY) * 0.5D - start.y;
            double z = (box.minZ + box.maxZ) * 0.5D - start.z;
            double along = x * forward.x + y * forward.y + z * forward.z;
            if (along >= 0.0D && along <= length
                    && Math.abs(x * right.x + y * right.y + z * right.z) <= BEAM_WIDTH / 2.0D
                    && Math.abs(x * up.x + y * up.y + z * up.z) <= BEAM_HEIGHT / 2.0D) {
                return true;
            }
            for (int axis = 1; axis <= 4; axis <<= 1) {
                for (int i = 0; i < corners.length; i++) {
                    if ((i & axis) == 0 && intersectsLineAABB(corners[i], corners[i | axis], box)) {
                        return true;
                    }
                }
            }

            return false;
        }
    }

    private static boolean intersectsLineAABB(Vec3 lineStart, Vec3 lineEnd, AABB aabb) {
        double[] tNear = {Double.NEGATIVE_INFINITY};
        double[] tFar = {Double.POSITIVE_INFINITY};

        if (!clipLineToPlane(lineStart.x, lineEnd.x, aabb.minX, aabb.maxX, tNear, tFar)) {
            return false;
        }
        if (!clipLineToPlane(lineStart.y, lineEnd.y, aabb.minY, aabb.maxY, tNear, tFar)) {
            return false;
        }
        if (!clipLineToPlane(lineStart.z, lineEnd.z, aabb.minZ, aabb.maxZ, tNear, tFar)) {
            return false;
        }
        if (tNear[0] > tFar[0]) {
            return false;
        }
        return tFar[0] >= 0 && tNear[0] <= 1;
    }

    private static boolean clipLineToPlane(double start, double end, double min, double max,
                                           double[] tNear, double[] tFar) {
        double tMin, tMax;

        if (end - start > 1e-6) {
            tMin = (min - start) / (end - start);
            tMax = (max - start) / (end - start);
        } else if (start - end > 1e-6) {
            tMin = (max - start) / (end - start);
            tMax = (min - start) / (end - start);
        } else {
            return start >= min && start <= max;
        }

        if (tMin > tNear[0]) tNear[0] = tMin;
        if (tMax < tFar[0]) tFar[0] = tMax;

        return tNear[0] <= tFar[0];
    }
}
