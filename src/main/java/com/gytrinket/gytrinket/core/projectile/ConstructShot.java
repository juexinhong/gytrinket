package com.gytrinket.gytrinket.core.projectile;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * 保留弹射物实例作为伤害来源。常规齐射不注册进世界的实体列表，旧存档和指令生成的实体仍能独立更新。
 * 这里只做一次直线扫掠，不运行原版投掷物的方块、流体、传送门、离开射手检测和阻力计算。
 */
public abstract class ConstructShot extends ConstructProjectile {
    public static final int LIFETIME = 60;
    // 每发弹只绑定一次方法引用。命中时仍按实时归属、队伍与存活状态判定。
    private final Predicate<Entity> targetFilter = this::canDamageTarget;
    private float waveLength;

    protected ConstructShot(EntityType<? extends ConstructShot> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    protected ConstructShot(EntityType<? extends ConstructShot> type, LivingEntity shooter, Level level) {
        super(type, shooter, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    public final boolean shouldBeSaved() {
        return false;
    }

    public final void launch() {
        ConstructShotBatch.launch(this);
    }

    @Override
    public final void tick() {
        advance(null, null);
    }

    final void advance(@Nullable MultipartHitScan.PathCandidates cache, @Nullable LongOpenHashSet activeChunks) {
        Vec3 velocity = getDeltaMovement();
        boolean server = !getLevel().isClientSide;
        double fraction = getLevel() instanceof ServerLevel world
                ? ConstructFlightBoundary.limit(world, position(), velocity, activeChunks) : 1.0D;
        if (fraction <= 0) {
            discard();
            return;
        }
        Vec3 end = position().add(fraction == 1.0D ? velocity : velocity.scale(fraction));
        if (server && hitOnPath(end, cache)) return;
        if (fraction < 1.0D) {
            // 边界清理不走正常寿命终点，避免无目标爆炸。批量弹仍发送实际终点供客户端收尾。
            if (cache != null) setPosRaw(end.x, end.y, end.z);
            discard();
            return;
        }
        boolean finished = server && (tickCount >= LIFETIME || velocity.lengthSqr() < 1.0E-9);
        if (cache != null && !finished) {
            // 批量弹不进入世界实体索引，途中只用起终点扫掠。命中和终点仍完整更新碰撞箱。
            setPosRaw(end.x, end.y, end.z);
        } else {
            setPos(end);
            if (finished) finishFlight();
        }
    }

    protected abstract boolean hitOnPath(Vec3 end, @Nullable MultipartHitScan.PathCandidates cache);
    public abstract void finishFlight();

    @Nullable
    protected final MultipartHitScan.Hit findTargetInPath(Vec3 start, Vec3 end,
                                                         @Nullable MultipartHitScan.PathCandidates cache) {
        return MultipartHitScan.findFirstOnPath(getLevel(), start, end, MultipartHitScan.DEFAULT_HITBOX_INFLATE,
                targetFilter, cache);
    }

    private boolean canDamageTarget(Entity target) {
        if (!target.isAlive()) return false;
        Entity shooter = getOwner();
        if (target == shooter) return false;
        if (shooter instanceof AbstractConstructEntity || hasCommander()) {
            Player player = getOwnerPlayer();
            if (player != null) return HostileTargetManager.shouldAttackPlayer(target, player);
            // 兼容指令生成的无主炮台。常规弹幕不会在玩家离线后转为无差别攻击。
            return isAddedToWorld() && !hasCommander();
        }
        return true;
    }

    /** 批量飞行的爆破弹在终点消息中携带实际溅射长度。 */
    public final void setWaveLength(double length) {
        waveLength = (float) length;
    }

    final float waveLength() {
        return waveLength;
    }

    @Override
    public final boolean isPickable() {
        return false;
    }
}
