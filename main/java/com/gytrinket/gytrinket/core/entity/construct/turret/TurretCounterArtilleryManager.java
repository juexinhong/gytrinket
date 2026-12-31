package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.TickScheduler;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.core.shield.type.ReflectShieldType;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.ProjectileScalePayload;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.shared.combat.TurretLineOfSight;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 炮火反制（Counter Artillery）机制管理器
 * <p>
 * 弹射物拦截与削弱使用已知伤害、兼容读取和可配置的基准值。
 * <ol>
 *   <li><b>L1 零副作用快速解析</b>：精准识别 {@link AbstractArrow}（按速度 × baseDamage）及原版火球、凋灵之首、潜影贝导弹等已知敌方弹射物。</li>
 *   <li><b>L2 只读反射解析（按类缓存）</b>：对第三方模组弹射物只读探测常见伤害方法/字段（{@code getDamage}/{@code getBaseDamage}/{@code damage} 等）。</li>
 *   <li>无法读取有效伤害时使用可配置的基准值。</li>
 * </ol>
 * 炮台子弹命中敌方弹射物时：消耗子弹并叠加削减量，按剩余伤害占比实时缩小弹射物渲染尺寸并削减伤害（箭矢直改 {@code baseDamage}，
 * 其余弹射物在 {@link LivingIncomingDamageEvent} 通用截减），当预期伤害被削减至 {@code <= 0} 时立即凌空摧毁该敌方弹射物。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class TurretCounterArtilleryManager {

    public static final String MECHANIC_SET = "turret_counter_artillery_items";

    /** 单发炮台子弹对敌方弹射物伤害的削减倍率（削减量 = 子弹伤害 × 该倍率） */
    public static final String KEY_INTERCEPT_EFFICIENCY = "intercept_efficiency";
    /** 无法解析出正伤害的控制类弹射物兜底基准伤害（血量） */
    public static final String KEY_FALLBACK_PROJECTILE_DAMAGE = "fallback_projectile_damage";
    /** 炮台子弹拦截敌方弹射物的碰撞箱外扩容差（格） */
    public static final String KEY_INTERCEPT_HITBOX_INFLATE = "intercept_hitbox_inflate";
    /** 炮台主动防空优先索敌半径（格，检测逼近己方的高危弹射物） */
    public static final String KEY_INTERCEPT_PRIORITY_RANGE = "intercept_priority_range";

    public static final double DEFAULT_INTERCEPT_EFFICIENCY = 3.0D;
    public static final double DEFAULT_FALLBACK_PROJECTILE_DAMAGE = 2.0D;
    public static final double DEFAULT_INTERCEPT_HITBOX_INFLATE = 0.45D;
    public static final double DEFAULT_INTERCEPT_PRIORITY_RANGE = 16.0D;

    /** 弹射物缩小后的最小视觉缩放比例 */
    private static final float MIN_RENDER_SCALE = 0.35F;

    /** 玩家炮火反制状态与已解析参数缓存（属性重算时刷新，避免每发子弹每刻重复解析 DefsManager） */
    private static final Map<UUID, CounterArtilleryParams> PLAYER_PARAMS = new ConcurrentHashMap<>();

    /** 已被炮火反制命中并叠加削弱的敌方弹射物状态（entityId -> state） */
    private static final Map<Integer, ProjectileInterceptState> INTERCEPTED_PROJECTILES = new ConcurrentHashMap<>();

    /** 按弹射物类缓存反射探测到的只读伤害读取器（Optional.empty() 表示该类无公开伤害字段/方法） */
    private static final Map<Class<?>, Optional<DamageAccessor>> REFLECTION_CACHE = new ConcurrentHashMap<>();
    private record CounterArtilleryParams(double efficiency, double fallbackDamage, double hitboxInflate, double priorityRange) {}

    private TurretCounterArtilleryManager() {}

    static {
        TickScheduler.register("turret_counter_artillery_cleanup", 100, () -> {
            long now = System.currentTimeMillis();
            INTERCEPTED_PROJECTILES.entrySet().removeIf(e -> now - e.getValue().lastTouchMillis > 15_000L);
        });
    }

    private static final class ProjectileInterceptState {
        final float initialDamage;
        final double originalArrowBaseDamage;
        final boolean arrowBaseDamageManaged;
        float accumulatedReduction;
        float remainingRatio = 1.0F;
        float lastSentRenderScale = 1.0F;
        int hitCount = 0;
        long lastTouchMillis;

        ProjectileInterceptState(float initialDamage, double originalArrowBaseDamage, boolean arrowBaseDamageManaged) {
            this.initialDamage = initialDamage;
            this.originalArrowBaseDamage = originalArrowBaseDamage;
            this.arrowBaseDamageManaged = arrowBaseDamageManaged;
            this.lastTouchMillis = System.currentTimeMillis();
        }
    }

    @FunctionalInterface
    private interface DamageAccessor {
        double read(Projectile projectile) throws Exception;
    }

    // ===== 装备状态检测 =====

    @SubscribeEvent
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();
        MinecraftServer server = event.getPlayer() != null
                ? event.getPlayer().getServer()
                : ServerLifecycleHooks.getCurrentServer();

        boolean enabled = false;
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (stack.isEmpty() || DisableSystem.isItemDisabled(playerUUID, stack)) {
                continue;
            }
            var item = stack.getItem();
            String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
            if (Config.isTurretCounterArtilleryModuleItem(item)
                    || (server != null && DefsManager.getEffectiveSpecialMechanicSets(server, itemId)
                            .contains(MECHANIC_SET))) {
                enabled = true;
                break;
            }
        }

        if (enabled) {
            double efficiency = Math.max(0.05D, resolveValue(server, playerUUID,
                    KEY_INTERCEPT_EFFICIENCY, DEFAULT_INTERCEPT_EFFICIENCY));
            double fallbackDamage = Math.max(0.5D, resolveValue(server, playerUUID,
                    KEY_FALLBACK_PROJECTILE_DAMAGE, DEFAULT_FALLBACK_PROJECTILE_DAMAGE));
            double hitboxInflate = Math.max(0.15D, resolveValue(server, playerUUID,
                    KEY_INTERCEPT_HITBOX_INFLATE, DEFAULT_INTERCEPT_HITBOX_INFLATE));
            double priorityRange = Math.max(4.0D, resolveValue(server, playerUUID,
                    KEY_INTERCEPT_PRIORITY_RANGE, DEFAULT_INTERCEPT_PRIORITY_RANGE));
            PLAYER_PARAMS.put(playerUUID, new CounterArtilleryParams(
                    efficiency, fallbackDamage, hitboxInflate, priorityRange));
        } else {
            PLAYER_PARAMS.remove(playerUUID);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PLAYER_PARAMS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            INTERCEPTED_PROJECTILES.remove(event.getEntity().getId());
        }
    }

    public static boolean hasCounterArtillery(@Nullable UUID playerUUID) {
        return playerUUID != null && PLAYER_PARAMS.containsKey(playerUUID);
    }

    // ===== 敌方弹射物判定 =====

    /**
     * 判断某弹射物是否为炮台应拦截的有效敌方弹射物：
     * 排除玩家与己方构造体发射的弹射物、反射护盾反弹弹射物、以及已静止插地的箭矢。
     */
    public static boolean isInterceptableEnemyProjectile(Projectile projectile,
                                                         TurretConstructEntity turret,
                                                         @Nullable Player ownerPlayer) {
        if (projectile == null || !projectile.isAlive() || projectile.isRemoved()) {
            return false;
        }
        if (projectile instanceof DroneBullet || projectile instanceof TurretMissileEntity) {
            return false;
        }
        if (ReflectShieldType.isReflectedProjectileEntity(projectile)) {
            return false;
        }
        // 箭矢插进方块时会设置 inGround，但 onGround 仍可能为 false。
        if (projectile instanceof AbstractArrow arrow
                && (arrow.onGround() || HostileTargetManager.isArrowGrounded(arrow))) {
            return false;
        }
        if (projectile.getDeltaMovement().lengthSqr() < 1.0E-4D && projectile.tickCount > 5) {
            return false;
        }

        Entity shooter = projectile.getOwner();
        if (shooter == turret) {
            return false;
        }
        if (ownerPlayer != null) {
            if (shooter == ownerPlayer) {
                return false;
            }
            if (shooter instanceof AbstractConstructEntity construct
                    && ownerPlayer.getUUID().equals(construct.getOwnerUUID())) {
                return false;
            }
            if (shooter instanceof LivingEntity livingShooter) {
                return HostileTargetManager.shouldAttackPlayer(livingShooter, ownerPlayer);
            }
            // 无主危险弹射物（如发射器射出的箭、无主火球等）也允许拦截
            return true;
        }
        return shooter == null || !(shooter instanceof Player);
    }

    // ===== 入口 A：炮台子弹飞行路径对撞拦截 =====

    /**
     * 当炮台发射的 {@link DroneBullet} 飞行时，检测路径上是否与敌方弹射物相撞；
     * 若命中则销毁本发炮台子弹，并对敌方弹射物施加削弱叠层（缩小尺寸、削减伤害，归零时直接摧毁）。
     *
     * @return 是否命中并拦截了某个敌方弹射物（true 表示炮台子弹已消耗销毁）
     */
    public static boolean tryInterceptOnBulletPath(DroneBullet bullet, Vec3 currentPos, Vec3 nextPos) {
        Entity shooter = bullet.getOwner();
        if (!(shooter instanceof TurretConstructEntity turret)) {
            return false;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        CounterArtilleryParams params = ownerUUID != null ? PLAYER_PARAMS.get(ownerUUID) : null;
        if (params == null) {
            return false;
        }
        Player ownerPlayer = turret.getOwner() instanceof Player p ? p : null;
        double inflate = params.hitboxInflate();

        AABB sweepBox = new AABB(currentPos, nextPos).inflate(inflate + 0.35D);
        if (!(bullet.level() instanceof ServerLevel level)) return false;
        List<Projectile> candidates = ConstructShotBatch.interceptionCandidates(level, bullet, sweepBox);
        if (candidates.isEmpty()) {
            return false;
        }

        Projectile closest = null;
        Vec3 closestHitPos = null;
        double closestDistSqr = Double.MAX_VALUE;
        for (Projectile proj : candidates) {
            if (proj.isRemoved() || !sweepBox.intersects(proj.getBoundingBox())) continue;
            AABB box = proj.getBoundingBox().inflate(inflate);
            Optional<Vec3> clip = box.contains(currentPos) ? Optional.of(currentPos) : box.clip(currentPos, nextPos);
            if (clip.isPresent()) {
                double d2 = currentPos.distanceToSqr(clip.get());
                if (d2 < closestDistSqr && isInterceptableEnemyProjectile(proj, turret, ownerPlayer)) {
                    closestDistSqr = d2;
                    closest = proj;
                    closestHitPos = clip.get();
                }
            }
        }

        if (closest == null) {
            return false;
        }

        applyInterceptHit(closest, bullet.getDamage(), params, closestHitPos);
        bullet.setPos(closestHitPos.x, closestHitPos.y, closestHitPos.z);
        bullet.finishFlight();
        return true;
    }

    // ===== 入口 B：炮台主动防空索敌（高危敌方弹射物优先拦截） =====

    /**
     * 快速验证上一刻追踪的来袭弹射物是否仍然在有效防空射程内（O(1)，无需扫世界）。
     */
    public static boolean isStillValidPriorityProjectile(@Nullable Projectile proj,
                                                         TurretConstructEntity turret,
                                                         LivingEntity owner,
                                                         Vec3 pivot,
                                                         float attackRange) {
        if (proj == null) {
            return false;
        }
        UUID ownerUUID = turret.getOwnerUUID();
        CounterArtilleryParams params = ownerUUID != null ? PLAYER_PARAMS.get(ownerUUID) : null;
        if (params == null) {
            return false;
        }
        Player ownerPlayer = owner instanceof Player p ? p : null;
        if (!isInterceptableEnemyProjectile(proj, turret, ownerPlayer)) {
            return false;
        }
        double priorityRange = Math.min(attackRange, params.priorityRange());
        Vec3 pos = proj.position();
        if (pivot.distanceToSqr(pos) > priorityRange * priorityRange) {
            return false;
        }
        if (!TurretAimMath.isWithinPitchLimit(pivot, pos)) return false;
        Vec3 ownerCenter = owner.position().add(0.0D, owner.getBbHeight() * 0.5D, 0.0D);
        Vec3 vel = proj.getDeltaMovement();
        boolean approachingOwner = vel.dot(ownerCenter.subtract(pos)) > 0.0D;
        boolean approachingTurret = vel.dot(pivot.subtract(pos)) > 0.0D;
        return (approachingOwner || approachingTurret || ownerCenter.distanceToSqr(pos) <= 36.0D)
                && TurretLineOfSight.canSee(turret, pivot, pos);
    }

    @Nullable
    public static Projectile acquirePriorityProjectileTarget(TurretConstructEntity turret,
                                                             LivingEntity owner,
                                                             Vec3 pivot,
                                                             float attackRange) {
        UUID ownerUUID = turret.getOwnerUUID();
        CounterArtilleryParams params = ownerUUID != null ? PLAYER_PARAMS.get(ownerUUID) : null;
        if (params == null) {
            return null;
        }
        double priorityRange = Math.min(attackRange, params.priorityRange());
        Player ownerPlayer = owner instanceof Player p ? p : null;

        AABB searchBox = new AABB(
                pivot.x - priorityRange, pivot.y - priorityRange, pivot.z - priorityRange,
                pivot.x + priorityRange, pivot.y + priorityRange, pivot.z + priorityRange);

        List<Projectile> candidates = turret.level().getEntitiesOfClass(
                Projectile.class, searchBox,
                proj -> !(proj instanceof DroneBullet || proj instanceof TurretMissileEntity) && !proj.isRemoved());
        if (candidates.isEmpty()) {
            return null;
        }

        Projectile best = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 ownerCenter = owner.position().add(0.0D, owner.getBbHeight() * 0.5D, 0.0D);

        for (Projectile proj : candidates) {
            Vec3 pos = proj.position();
            double distToTurretSqr = pivot.distanceToSqr(pos);
            if (distToTurretSqr > priorityRange * priorityRange) {
                continue;
            }
            // 判断该弹射物是否正在逼近玩家或炮台（优先拦截来袭威胁，而非已经飞远的流弹）
            Vec3 vel = proj.getDeltaMovement();
            boolean approachingOwner = vel.dot(ownerCenter.subtract(pos)) > 0.0D;
            boolean approachingTurret = vel.dot(pivot.subtract(pos)) > 0.0D;
            double distToOwner = ownerCenter.distanceTo(pos);
            if (!approachingOwner && !approachingTurret && distToOwner > 6.0D) {
                continue;
            }
            double score = Math.min(distToOwner, Math.sqrt(distToTurretSqr));
            if (approachingOwner) {
                score *= 0.65D;
            }
            // 严格小于保留原有同分顺序，前方有遮挡时仍继续寻找下一个有效目标。
            if (score < bestScore && TurretAimMath.isWithinPitchLimit(pivot, pos)
                    && isInterceptableEnemyProjectile(proj, turret, ownerPlayer)
                    && TurretLineOfSight.canSee(turret, pivot, pos)) {
                bestScore = score;
                best = proj;
            }
        }
        return best;
    }

    // ===== 核心削减逻辑与伤害估算 =====

    private static void applyInterceptHit(Projectile targetProj,
                                          float bulletDamage,
                                          CounterArtilleryParams params,
                                          Vec3 hitPos) {
        float reduction = (float) Math.max(0.05D, bulletDamage * params.efficiency());

        ProjectileInterceptState state = INTERCEPTED_PROJECTILES.computeIfAbsent(targetProj.getId(), id -> {
            float initialDamage = resolveProjectileInitialDamage(targetProj, (float) params.fallbackDamage());
            if (targetProj instanceof AbstractArrow arrow) {
                return new ProjectileInterceptState(initialDamage, arrow.getBaseDamage(), true);
            }
            return new ProjectileInterceptState(initialDamage, 0.0D, false);
        });

        state.accumulatedReduction += reduction;
        state.hitCount++;
        state.lastTouchMillis = System.currentTimeMillis();

        TurretAimMath.InterceptOutcome outcome = TurretAimMath.computeCounterArtilleryIntercept(
                state.initialDamage, state.accumulatedReduction, MIN_RENDER_SCALE);
        state.remainingRatio = outcome.remainingRatio();

        Level level = targetProj.level();
        if (outcome.destroyed()) {
            INTERCEPTED_PROJECTILES.remove(targetProj.getId());
            targetProj.discard();
            if (level instanceof ServerLevel serverLevel) {
                if (!ConstructShotBatch.fullInterceptionEffect(serverLevel, hitPos)) {
                    serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 2, 0.1, 0.1, 0.1, 0.1);
                    return;
                }
                serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 8, 0.15, 0.15, 0.15, 0.12);
                serverLevel.sendParticles(ParticleTypes.POOF, hitPos.x, hitPos.y, hitPos.z, 3, 0.08, 0.08, 0.08, 0.03);
                serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                        SoundEvents.SHIELD_BLOCK, SoundSource.NEUTRAL, 0.35F, 1.65F);
            }
            return;
        }

        // 未完全摧毁：1. 箭矢直接同步下调 baseDamage
        if (state.arrowBaseDamageManaged && targetProj instanceof AbstractArrow arrow) {
            arrow.setBaseDamage(Math.max(0.0D, state.originalArrowBaseDamage * outcome.remainingRatio()));
        }

        // 2. 仅当缩放比例有明显变化时才发包同步，避免达到最小缩放后高频重复发包
        if (Math.abs(outcome.renderScale() - state.lastSentRenderScale) > 0.01F) {
            state.lastSentRenderScale = outcome.renderScale();
            PacketDistributor.sendToPlayersTrackingEntity(
                    targetProj, new ProjectileScalePayload(targetProj.getId(), outcome.renderScale()));
        }

        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                    4, 0.08, 0.08, 0.08, 0.06);
        }
    }

    /**
     * 估算敌方弹射物的初始伤害。
     * 依次使用已知类型、兼容伤害访问器和兜底基准值。
     */
    private static float resolveProjectileInitialDamage(Projectile projectile, float fallback) {
        // L1: 原版及继承 AbstractArrow 的箭矢/弩箭/三叉戟等
        if (projectile instanceof AbstractArrow arrow) {
            return TurretAimMath.computeArrowExpectedDamage(
                    arrow.getBaseDamage(), arrow.getDeltaMovement().length(), arrow.isCritArrow());
        }
        // L1: 原版非箭矢已知伤害弹射物
        if (projectile instanceof WitherSkull) {
            return 8.0F;
        }
        if (projectile instanceof LargeFireball) {
            return 6.0F;
        }
        if (projectile instanceof SmallFireball) {
            return 5.0F;
        }
        if (projectile instanceof ShulkerBullet) {
            return 4.0F;
        }
        if (projectile instanceof LlamaSpit) {
            return 1.0F;
        }
        if (projectile instanceof DragonFireball || projectile instanceof AbstractWindCharge
                || projectile instanceof ThrownPotion) {
            return fallback;
        }

        // L2: 按类缓存的第三方模组伤害访问器
        float reflected = readDamageViaReflection(projectile);
        if (reflected > 0.05F) {
            return reflected;
        }

        return fallback;
    }

    private static float readDamageViaReflection(Projectile projectile) {
        Optional<DamageAccessor> accessor = REFLECTION_CACHE.computeIfAbsent(projectile.getClass(),
                TurretCounterArtilleryManager::findDamageAccessor);
        if (accessor.isEmpty()) {
            return -1.0F;
        }
        try {
            double value = accessor.get().read(projectile);
            if (Double.isFinite(value) && value > 0.05D && value < 100000.0D) {
                return (float) value;
            }
        } catch (Throwable ignored) {
        }
        return -1.0F;
    }

    private static Optional<DamageAccessor> findDamageAccessor(Class<?> cls) {
        String[] methodNames = {"getDamage", "getBaseDamage", "getAttackDamage", "damage"};
        for (String name : methodNames) {
            try {
                Method m = cls.getMethod(name);
                Class<?> ret = m.getReturnType();
                if (ret == float.class || ret == double.class || ret == int.class
                        || Number.class.isAssignableFrom(ret)) {
                    m.setAccessible(true);
                    return Optional.of(p -> ((Number) m.invoke(p)).doubleValue());
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
            }
        }

        String[] fieldNames = {"damage", "baseDamage", "attackDamage", "projectileDamage", "dmg"};
        for (Class<?> cur = cls; cur != null && cur != Entity.class && cur != Object.class; cur = cur.getSuperclass()) {
            for (String name : fieldNames) {
                try {
                    Field f = cur.getDeclaredField(name);
                    Class<?> type = f.getType();
                    if (type == float.class || type == double.class || type == int.class
                            || Number.class.isAssignableFrom(type)) {
                        f.setAccessible(true);
                        return Optional.of(p -> ((Number) f.get(p)).doubleValue());
                    }
                } catch (NoSuchFieldException ignored) {
                } catch (Throwable ignored) {
                }
            }
        }
        return Optional.empty();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingIncomingDamageHighest(LivingIncomingDamageEvent event) {
        // 对被削弱的非箭矢弹射物统一截减伤害。
        Entity direct = event.getSource().getDirectEntity();
        ProjectileInterceptState state = direct != null ? INTERCEPTED_PROJECTILES.get(direct.getId()) : null;
        if (state == null || state.arrowBaseDamageManaged) {
            return;
        }
        float originalDamage = event.getAmount();
        if (originalDamage <= 0.0F) {
            return;
        }

        // 同时按绝对削减与比例削减取更低值，保证即使估算值与实际伤害不同，累积削减依然 100% 生效
        float bySub = Math.max(0.0F, originalDamage - state.accumulatedReduction);
        float byRatio = originalDamage * state.remainingRatio;
        float finalDamage = Math.min(bySub, byRatio);

        if (finalDamage <= 0.01F) {
            event.setCanceled(true);
            if (direct.isAlive()) {
                direct.discard();
            }
            INTERCEPTED_PROJECTILES.remove(direct.getId());
        } else {
            event.setAmount(finalDamage);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        // 拦截被削弱至极低伤害的弹射物触发的爆炸。
        Entity direct = event.getExplosion().getDirectSourceEntity();
        if (direct != null) {
            ProjectileInterceptState state = INTERCEPTED_PROJECTILES.get(direct.getId());
            if (state != null && state.remainingRatio <= 0.01F) {
                event.setCanceled(true);
            }
        }
    }

    private static double resolveValue(@Nullable MinecraftServer server, UUID playerUUID, String key, double fallback) {
        return DefsManager.resolveMechanicValue(server, playerUUID, MECHANIC_SET, key,
                MechanicValueDefs.defaultValueOf(MECHANIC_SET, key, fallback));
    }
}
