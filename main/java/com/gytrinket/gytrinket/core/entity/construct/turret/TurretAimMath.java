package com.gytrinket.gytrinket.core.entity.construct.turret;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 炮台三维索敌、俯仰角约束、超额攻速转化与惯性推挤数学工具
 * （无实体静态初始化依赖，可供回归测试直接调用）。
 */
public final class TurretAimMath {

    /** 炮台最大俯仰角（度）：全向无限制（[-90°, +90°] 覆盖整个三维球面） */
    public static final float MAX_PITCH_DEGREES = 90.0F;

    /** 单刻最大射弹数：每刻最多发射 2 发（左右炮管各 1 发） */
    public static final double MAX_SHOTS_PER_TICK = 2.0D;

    /** 超出攻速上限后转化为伤害的效率：超出射速上限的比例按 1:1 等价转化为子弹伤害倍率（不损失 DPS） */
    public static final double OVERFLOW_DAMAGE_PER_ATTACK_SPEED = 1.0D;

    /** 战争机器齐射导弹对数默认上限（超出部分等价提升现有导弹伤害） */
    public static final int DEFAULT_MAX_MISSILE_PAIRS = 15;

    /** 炮台单轮连发次数默认阈值（新星漂移 v0.17.0+ 原版为 64 发弹匣，打满后进入停火装填期） */
    public static final int DEFAULT_SHOTS_PER_BURST = 64;
    /** 炮台基础装填等待时间（秒），随攻速倍率缩短 */
    public static final double DEFAULT_RELOAD_DURATION_SECONDS = 1.5D;
    /** 高攻速下装填等待的最短刻数下限（tick），避免停火与导弹齐射窗口退化为 0 */
    public static final int MIN_RELOAD_TICKS = 6;
    /** 战争机器装填期内相邻两对导弹的最大发射间隔（tick），避免低攻速/低等级时间隔过长 */
    public static final int MAX_MISSILE_PAIR_INTERVAL_TICKS = 7;

    /** 战争机器导弹初始弹出速度（格/刻）：慢速离舱展翼 */
    public static final double MISSILE_INITIAL_SPEED = 0.18D;
    /** 战争机器导弹最大巡航/冲刺速度（格/刻）：由慢变快加速后的极速 */
    public static final double MISSILE_MAX_SPEED = 1.45D;
    /** 战争机器导弹无动力离舱滑行刻数（tick），之后火箭点火由慢变快加速 */
    public static final int MISSILE_COAST_TICKS = 4;

    private TurretAimMath() {}

    /**
     * 战争机器导弹新星漂移式三维运动状态（机头朝向单位向量 + 惯性速度向量）。
     */
    public record MissileKinematics(Vec3 heading, Vec3 velocity) {}

    /**
     * 沿三维大圆（Rodrigues 轴角旋转）将单位向量 {@code currentDir} 向 {@code targetDir}
     * 旋转至多 {@code maxTurnRadians} 弧度。无万向节锁，完全等价于新星漂移 2D 恒定角速度转向在三维空间的推广。
     */
    public static Vec3 rotateDirectionToward(Vec3 currentDir, Vec3 targetDir, double maxTurnRadians) {
        if (currentDir.lengthSqr() < 1.0E-8D) {
            return targetDir.lengthSqr() > 1.0E-8D ? targetDir.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        }
        if (targetDir.lengthSqr() < 1.0E-8D || maxTurnRadians <= 0.0D) {
            return currentDir.normalize();
        }
        Vec3 from = currentDir.normalize();
        Vec3 to = targetDir.normalize();
        double dot = Mth.clamp(from.dot(to), -1.0D, 1.0D);
        double angle = Math.acos(dot);
        if (angle <= maxTurnRadians || angle < 1.0E-6D) {
            return to;
        }

        Vec3 axis = from.cross(to);
        double axisLenSq = axis.lengthSqr();
        if (axisLenSq < 1.0E-10D) {
            // 近 180° 反向：选一个稳定垂直轴
            Vec3 ref = Math.abs(from.y) < 0.9D ? new Vec3(0.0D, 1.0D, 0.0D) : new Vec3(1.0D, 0.0D, 0.0D);
            axis = from.cross(ref).normalize();
        } else {
            axis = axis.scale(1.0D / Math.sqrt(axisLenSq));
        }

        double cos = Math.cos(maxTurnRadians);
        double sin = Math.sin(maxTurnRadians);
        // Rodrigues 旋转公式（from ⊥ axis，故 axis·from = 0）
        return from.scale(cos).add(axis.cross(from).scale(sin)).normalize();
    }

    /**
     * 推进一步战争机器追踪导弹的新星漂移风格物理运动：
     * <ol>
     *   <li><b>离舱慢速滑行阶段（0 ~ {@link #MISSILE_COAST_TICKS}-1 刻）</b>：
     *       导弹以低初速从左右导弹翼向外弹出并受轻微阻尼减速，同时机头开始向目标缓转，
     *       还原新星漂移原版导弹“先慢速弹出散开、再点火加速”的标志性节奏；</li>
     *   <li><b>点火加速与惯性漂移追踪阶段（≥ {@link #MISSILE_COAST_TICKS} 刻）</b>：
     *       遵循新星漂移 {@code motion_add(heading, thrust) + vel *= drag} 物理模型并扩展至三维大圆转向——
     *       推力由小到大渐进攀升，使导弹速度平滑地<b>由慢变快</b>（约 0.13 → 1.45 格/刻），
     *       转向时因真实速度惯性划出自然优雅的三维弧线；过冲目标时自动适度收油加大转角以防无限绕圈。</li>
     * </ol>
     */
    public static MissileKinematics stepNovaDriftMissile(Vec3 currentHeading,
                                                         Vec3 currentVelocity,
                                                         @Nullable Vec3 toTarget,
                                                         int ageTicks) {
        Vec3 heading = currentHeading.lengthSqr() > 1.0E-8D
                ? currentHeading.normalize()
                : (currentVelocity.lengthSqr() > 1.0E-8D ? currentVelocity.normalize() : new Vec3(0.0D, 0.0D, 1.0D));

        Vec3 desiredDir = null;
        double targetDist = Double.POSITIVE_INFINITY;
        if (toTarget != null && toTarget.lengthSqr() > 1.0E-8D) {
            targetDist = toTarget.length();
            desiredDir = toTarget.scale(1.0D / targetDist);
        }

        if (ageTicks < MISSILE_COAST_TICKS) {
            // 离舱滑行：轻微阻尼保持慢速展翼；后半段开始将机头旋向目标
            if (desiredDir != null && ageTicks >= 1) {
                heading = rotateDirectionToward(heading, desiredDir, Math.toRadians(12.0D));
            }
            Vec3 coastVel = currentVelocity.scale(0.90D);
            return new MissileKinematics(heading, coastVel);
        }

        int ignitionTicks = ageTicks - MISSILE_COAST_TICKS;
        double currentSpeed = currentVelocity.length();
        boolean overshooting = false;
        if (desiredDir != null && currentSpeed > 0.25D) {
            double alignment = currentVelocity.scale(1.0D / currentSpeed).dot(desiredDir);
            overshooting = alignment < 0.25D && targetDist < 6.0D;
        }

        double turnDegPerTick;
        if (overshooting) {
            turnDegPerTick = 26.0D;
        } else if (targetDist < 4.5D) {
            turnDegPerTick = 22.0D;
        } else if (ignitionTicks < 8) {
            // 点火初期速度仍较慢，机头可以灵活折向目标
            turnDegPerTick = 18.0D;
        } else {
            turnDegPerTick = 14.5D;
        }

        if (desiredDir != null) {
            heading = rotateDirectionToward(heading, desiredDir, Math.toRadians(turnDegPerTick));
        }

        // 推力随点火时间由小到大平滑爬升，令导弹呈现鲜明的“由慢变快”加速曲线
        double thrust = Math.min(0.098D, 0.028D + ignitionTicks * 0.0048D);
        double drag = overshooting ? 0.88D : 0.935D;
        Vec3 nextVel = currentVelocity.scale(drag).add(heading.scale(thrust));
        double nextSpeed = nextVel.length();
        if (nextSpeed > MISSILE_MAX_SPEED) {
            nextVel = nextVel.scale(MISSILE_MAX_SPEED / nextSpeed);
        }
        return new MissileKinematics(heading, nextVel);
    }

    /**
     * 战争机器导弹齐射数量与溢出伤害转化结果。
     *
     * @param rawPairs                 按等级计算的理论导弹对数
     * @param actualPairs              实际齐射对数（封顶于 {@code maxPairs}）
     * @param overflowDamageMultiplier 超出对数上限后等价转化到每枚导弹的伤害倍率（未超出时为 1.0）
     */
    public record MissileVolleyComputation(int rawPairs, int actualPairs, double overflowDamageMultiplier) {}

    /**
     * 计算战争机器单次齐射的导弹对数与超上限溢出伤害倍率。
     * <p>
     * 规则：基础保底 {@code basePairs} 对，每达到 {@code levelsPerPair} 级光点等级增加 1 对；
     * 实际齐射对数封顶于 {@code maxPairs}（默认 15 对），超出上限的部分按 {@code rawPairs / maxPairs}
     * 等价转化为现有导弹的伤害倍率，避免高光点等级下实体数量失控同时保持 DPS 线性成长。
     */
    public static MissileVolleyComputation computeWarMachineMissileVolley(int modLevel,
                                                                          int basePairs,
                                                                          int levelsPerPair,
                                                                          int maxPairs) {
        int safeLevel = Math.max(0, modLevel);
        int safeBase = Math.max(0, basePairs);
        int bonusPairs = levelsPerPair > 0 ? (safeLevel / levelsPerPair) : 0;
        int rawPairs = safeBase + bonusPairs;
        if (rawPairs <= 0) {
            return new MissileVolleyComputation(0, 0, 1.0D);
        }
        int safeMax = Math.max(1, maxPairs);
        if (rawPairs <= safeMax) {
            return new MissileVolleyComputation(rawPairs, rawPairs, 1.0D);
        }
        double overflowMultiplier = (double) rawPairs / (double) safeMax;
        return new MissileVolleyComputation(rawPairs, safeMax, overflowMultiplier);
    }

    /**
     * 计算炮台打满单轮射击计数后的装填停火时长（tick）。
     * <p>
     * 遵循新星漂移机制：装填停火时间随攻击速度倍率成反比缩短，并保留 {@link #MIN_RELOAD_TICKS} 下限。
     */
    public static int computeReloadDurationTicks(double baseReloadSeconds, double attackSpeedMultiplier) {
        if (baseReloadSeconds <= 0.0D) {
            return 0;
        }
        double safeSpeed = Math.max(0.1D, attackSpeedMultiplier);
        int rawTicks = (int) Math.round((baseReloadSeconds * 20.0D) / safeSpeed);
        return Math.max(MIN_RELOAD_TICKS, rawTicks);
    }

    /**
     * 计算战争机器在装填等待期的第 {@code elapsedReloadTicks} 刻（从 0 起）应发射的导弹对数。
     * <p>
     * 第 0 刻立刻发射首对，其余对数均匀分布在不超过 {@code (totalPairs - 1) * MAX_MISSILE_PAIR_INTERVAL_TICKS}
     * 且不超过装填窗口的实际跨度内：高攻速/多对数时按装填时长均分错峰，低攻速/少对数时相邻两对间隔最长不超过 7 刻。
     */
    public static int computeMissilePairsToFireThisTick(int totalPairs,
                                                        int totalReloadTicks,
                                                        int elapsedReloadTicks,
                                                        int alreadyFiredPairs) {
        int remaining = totalPairs - alreadyFiredPairs;
        if (remaining <= 0) {
            return 0;
        }
        if (totalPairs == 1) {
            return remaining;
        }
        int safeTotalTicks = Math.max(1, totalReloadTicks);
        int maxSpanByInterval = (totalPairs - 1) * MAX_MISSILE_PAIR_INTERVAL_TICKS;
        int effectiveSpanTicks = Math.min(safeTotalTicks - 1, maxSpanByInterval);
        if (effectiveSpanTicks <= 0 || elapsedReloadTicks >= effectiveSpanTicks) {
            return remaining;
        }
        double progress = (double) Math.max(0, elapsedReloadTicks) / (double) effectiveSpanTicks;
        int targetCumulative = 1 + (int) Math.floor(progress * (totalPairs - 1) + 1.0E-6D);
        return Mth.clamp(targetCumulative - alreadyFiredPairs, 0, remaining);
    }

    /**
     * 计算据点防守对受护盾保护炮台的护盾效果强度/半径倍率。
     *
     * @param hasPointDefense       炮台是否具备据点防守形态
     * @param isProtectedByShield   炮台是否正受护盾移植保护
     * @param bonus                 加成比例（默认 0.30 即 +30%）
     * @return 乘算倍率（未满足条件时返回 1.0）
     */
    public static double computePointDefenseShieldMultiplier(boolean hasPointDefense,
                                                             boolean isProtectedByShield,
                                                             double bonus) {
        if (!hasPointDefense || !isProtectedByShield) {
            return 1.0D;
        }
        return 1.0D + Math.max(0.0D, bonus);
    }

    /**
     * 炮火反制拦截结算结果。
     *
     * @param remainingDamage 拦截后的剩余预期伤害
     * @param remainingRatio  剩余伤害占比（0~1）
     * @param renderScale     敌方弹射物缩小后的渲染缩放倍率（销毁时为 0）
     * @param destroyed       是否已削减至 ≤ 0 并应立即销毁该敌方弹射物
     */
    public record InterceptOutcome(float remainingDamage, float remainingRatio, float renderScale, boolean destroyed) {}

    /**
     * 计算炮火反制叠层削减后的敌方弹射物状态。
     */
    public static InterceptOutcome computeCounterArtilleryIntercept(float initialDamage,
                                                                    float accumulatedReduction,
                                                                    float minRenderScale) {
        float safeInitial = Math.max(0.0F, initialDamage);
        float safeReduction = Math.max(0.0F, accumulatedReduction);
        float remaining = Math.max(0.0F, safeInitial - safeReduction);
        if (safeInitial <= 1.0E-4F || remaining <= 1.0E-4F) {
            return new InterceptOutcome(0.0F, 0.0F, 0.0F, true);
        }
        float ratio = Mth.clamp(remaining / safeInitial, 0.0F, 1.0F);
        float scale = Mth.clamp(Math.max(minRenderScale, ratio), 0.1F, 1.0F);
        return new InterceptOutcome(remaining, ratio, scale, false);
    }

    /**
     * 按原版 AbstractArrow 伤害公式估算箭矢类弹射物预期伤害。
     */
    public static float computeArrowExpectedDamage(double baseDamage, double speed, boolean isCrit) {
        double safeBase = Math.max(0.0D, baseDamage);
        double safeSpeed = Math.max(0.1D, speed);
        double raw = Mth.clamp(safeSpeed * safeBase, 0.0D, 10000.0D);
        double dmg = Math.ceil(raw);
        if (isCrit) {
            dmg += Math.ceil(dmg * 0.25D);
        }
        return (float) Math.max(0.5D, dmg);
    }

    /**
     * 炮火反制防空提前量预判：根据子弹速度与敌方弹射物速度计算一阶提前交汇点。
     */
    public static Vec3 computeInterceptLeadPoint(Vec3 shooterPos, Vec3 projPos, Vec3 projVel, double bulletSpeed) {
        double dist = shooterPos.distanceTo(projPos);
        double safeSpeed = Math.max(0.2D, bulletSpeed);
        double leadTicks = Mth.clamp(dist / safeSpeed, 0.0D, 8.0D);
        return projPos.add(projVel.scale(leadTicks));
    }

    /**
     * 攻速封顶与溢出转伤计算结果。
     *
     * @param effectiveShotsPerTick    实际每刻射弹数（上限 {@link #MAX_SHOTS_PER_TICK}）
     * @param overflowDamageMultiplier 超出攻速上限后转化的伤害倍率（未超出时为 1.0）
     */
    public record FireRateComputation(double effectiveShotsPerTick, double overflowDamageMultiplier) {}

    /**
     * 计算炮台实际每刻射弹数与超额攻速转化的伤害倍率。
     * <p>
     * 当理论射速达到并超过每刻 2 发（左右双管均每刻出弹）时，射速封顶于 2 发/刻，
     * 超出上限的比例按 1:1 等价转化为子弹伤害倍率（与强袭模块的溢出比例换算口径一致，保证 DPS 不损失）。
     */
    public static FireRateComputation computeFireRateAndOverflowDamage(double baseIntervalSeconds,
                                                                       double attackSpeedMultiplier) {
        double safeInterval = Math.max(1.0E-4D, baseIntervalSeconds);
        double rawShotsPerTick = Math.max(0.0D, attackSpeedMultiplier) / (safeInterval * 20.0D);
        if (rawShotsPerTick <= MAX_SHOTS_PER_TICK) {
            return new FireRateComputation(rawShotsPerTick, 1.0D);
        }
        double overflowRatio = (rawShotsPerTick - MAX_SHOTS_PER_TICK) / MAX_SHOTS_PER_TICK;
        double damageMultiplier = 1.0D + overflowRatio * OVERFLOW_DAMAGE_PER_ATTACK_SPEED;
        return new FireRateComputation(MAX_SHOTS_PER_TICK, damageMultiplier);
    }

    /**
     * 计算从 {@code from} 指向 {@code to} 的 Minecraft 俯仰角（度）：
     * 目标在上方时为负值（抬头），在下方时为正值（低头）。
     */
    public static float computePitchDegrees(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-6D) {
            if (Math.abs(dy) < 1.0E-6D) {
                return 0.0F;
            }
            return dy > 0.0D ? -90.0F : 90.0F;
        }
        return (float) -Math.toDegrees(Math.atan2(dy, horizontal));
    }

    /**
     * 判断从 {@code from} 瞄准 {@code to} 时所需俯仰角是否在合法射界内（全向无俯仰角限制，始终返回 true）。
     */
    public static boolean isWithinPitchLimit(Vec3 from, Vec3 to) {
        return Math.abs(computePitchDegrees(from, to)) <= MAX_PITCH_DEGREES + 1.0E-4F;
    }

    /**
     * 在目标碰撞箱上选择最佳瞄准点（全向三维索敌，无俯仰角限制）。
     * <p>
     * 直接瞄准目标躯干中偏上位置（55% 高度），覆盖头顶正上方至脚下正下方全部立体空间。
     */
    @Nullable
    public static Vec3 selectReachableAimPoint(Vec3 pivot, AABB targetBox, double closeOverlapMargin) {
        double cx = (targetBox.minX + targetBox.maxX) * 0.5D;
        double cz = (targetBox.minZ + targetBox.maxZ) * 0.5D;
        double height = Math.max(0.1D, targetBox.maxY - targetBox.minY);
        double preferredY = targetBox.minY + height * 0.55D;
        return new Vec3(cx, preferredY, cz);
    }

    /** 渲染器基础缩放比例（与 TurretRenderer.scale 保持完全一致） */
    public static final double MODEL_RENDER_SCALE = 0.9D;
    /** 模型 1 像素对应的世界格数（0.9 / 16 = 0.05625 格/像素） */
    public static final double MODEL_PIXEL_TO_BLOCK = MODEL_RENDER_SCALE / 16.0D;
    /** 炮台耳轴俯仰枢轴高度（模型像素：9.6 px → 0.54 × scale 格） */
    public static final double PIVOT_Y_PIXELS = 9.6D;

    /** 机炮炮口相对耳轴枢轴的精确模型像素偏移（前伸 23.0 px，左右 ±3.5 px，局部向上 +3.5 px） */
    public static final double MUZZLE_FORWARD_PX = 23.0D;
    public static final double MUZZLE_SIDE_PX = 3.5D;
    public static final double MUZZLE_UP_PX = 3.5D;

    /** 战争机器双排导弹发射巢相对耳轴枢轴的精确模型像素偏移（外翼 m1 / 内上翼 m2） */
    public static final double WM_OUTER_MISSILE_FORWARD_PX = 18.5D;
    public static final double WM_OUTER_MISSILE_SIDE_PX = 12.0D;
    public static final double WM_OUTER_MISSILE_UP_PX = 3.0D;
    public static final double WM_INNER_MISSILE_FORWARD_PX = 20.5D;
    public static final double WM_INNER_MISSILE_SIDE_PX = 9.0D;
    public static final double WM_INNER_MISSILE_UP_PX = 5.0D;

    /** 双侧抛弹口相对耳轴枢轴的精确模型像素偏移 */
    public static final double EJECT_PORT_FORWARD_PX = 9.0D;
    public static final double EJECT_PORT_SIDE_PX = 7.0D;
    public static final double EJECT_PORT_UP_PX = 5.4D;

    /** 炮台头部三维正交基（前向、水平右向、局部上向） */
    public record TurretBasis(Vec3 forward, Vec3 right, Vec3 up) {}

    /**
     * 按 Minecraft 实体偏航角与俯仰角计算炮台主体（{@code turret_head}）的精确三维正交基：
     * <ul>
     *   <li>{@code forward}：炮口瞄准方向单位向量（{@code pitch < 0} 为抬头向上）；</li>
     *   <li>{@code right}：实体右侧水平单位向量（{@code yaw = 0} 朝南 {@code +Z} 时指向西 {@code -X}）；</li>
     *   <li>{@code up}：垂直于炮管的局部上方单位向量（{@code right × forward}）。</li>
     * </ul>
     */
    public static TurretBasis computeTurretBasis(float yawDegrees, float pitchDegrees) {
        double yawRad = Math.toRadians(yawDegrees);
        double pitchRad = Math.toRadians(clampPitch(pitchDegrees));
        double cosPitch = Math.cos(pitchRad);
        Vec3 forward = new Vec3(
                -Math.sin(yawRad) * cosPitch,
                -Math.sin(pitchRad),
                Math.cos(yawRad) * cosPitch
        ).normalize();
        Vec3 right = new Vec3(-Math.cos(yawRad), 0.0D, -Math.sin(yawRad)).normalize();
        Vec3 up = right.cross(forward).normalize();
        return new TurretBasis(forward, right, up);
    }

    /**
     * 计算耳轴俯仰枢轴相对实体脚底的高度（格）：严格对齐模型 {@code 9.6 px × 0.9 / 16 × scale}。
     */
    public static double computePivotHeight(float entityScale) {
        return PIVOT_Y_PIXELS * MODEL_PIXEL_TO_BLOCK * Math.max(0.05F, entityScale);
    }

    /**
     * 将 {@code turret_head} 局部像素偏移（相对耳轴枢轴）严格变换为相对实体脚底的世界偏移向量。
     */
    public static Vec3 computeModelLocalOffsetFromFeet(float yawDegrees,
                                                       float pitchDegrees,
                                                       float entityScale,
                                                       double forwardPx,
                                                       double rightPx,
                                                       double upPx) {
        float safeScale = Math.max(0.05F, entityScale);
        double px = MODEL_PIXEL_TO_BLOCK * safeScale;
        TurretBasis basis = computeTurretBasis(yawDegrees, pitchDegrees);
        return new Vec3(0.0D, computePivotHeight(safeScale), 0.0D)
                .add(basis.forward().scale(forwardPx * px))
                .add(basis.right().scale(rightPx * px))
                .add(basis.up().scale(upPx * px));
    }

    /**
     * 计算精确校准后的炮口出弹世界坐标（严格匹配任意体型倍率 {@code scale} 与任意三维俯仰角）：
     * <ul>
     *   <li>常规距离：子弹严格从对应侧炮管前端磁轨口（前 {@code 23 px}、侧 {@code ±3.5 px}、上 {@code +3.5 px}）射出；</li>
     *   <li>贴脸/极近距离：仅沿前向平滑收回，防止炮口伸穿目标碰撞箱导致漏判，同时保持侧向与高度对齐。</li>
     * </ul>
     *
     * @param sideSign {@code -1.0} 为实体左侧炮管，{@code +1.0} 为实体右侧炮管
     */
    public static Vec3 computeCalibratedMuzzlePosition(Vec3 entityFeetPos,
                                                       Vec3 aimPoint,
                                                       float yawDegrees,
                                                       float pitchDegrees,
                                                       double sideSign,
                                                       float entityScale) {
        float safeScale = Math.max(0.05F, entityScale);
        double px = MODEL_PIXEL_TO_BLOCK * safeScale;
        Vec3 pivot = entityFeetPos.add(0.0D, computePivotHeight(safeScale), 0.0D);
        TurretBasis basis = computeTurretBasis(yawDegrees, pitchDegrees);

        double fullForward = MUZZLE_FORWARD_PX * px;
        double dist = pivot.distanceTo(aimPoint);
        double pullBackThreshold = fullForward + 0.35D * safeScale;
        if (dist <= 0.45D * safeScale) {
            return pivot.add(basis.up().scale(MUZZLE_UP_PX * px * 0.5D));
        }
        double forwardDist = dist < pullBackThreshold
                ? Math.max(0.0D, dist - 0.35D * safeScale)
                : fullForward;
        double sideFactor = dist < pullBackThreshold
                ? Mth.clamp((dist - 0.45D * safeScale) / Math.max(0.1D, pullBackThreshold - 0.45D * safeScale), 0.0D, 1.0D)
                : 1.0D;

        return pivot
                .add(basis.forward().scale(forwardDist))
                .add(basis.right().scale(MUZZLE_SIDE_PX * sideSign * px * sideFactor))
                .add(basis.up().scale(MUZZLE_UP_PX * px));
    }

    /**
     * 计算精确校准后的战争机器导弹发射点（在左右外翼 / 内上翼导弹挂架间交替发射，严格随俯仰角与体型缩放同步）。
     *
     * @param side {@code -1.0} 为实体左翼，{@code +1.0} 为实体右翼
     */
    public static Vec3 computeWarMachineMissileSpawnPosition(Vec3 entityFeetPos,
                                                             float yawDegrees,
                                                             float pitchDegrees,
                                                             int pairIndex,
                                                             double side,
                                                             float entityScale) {
        boolean outerPod = (pairIndex & 1) == 0;
        double fwdPx = outerPod ? WM_OUTER_MISSILE_FORWARD_PX : WM_INNER_MISSILE_FORWARD_PX;
        double sidePx = (outerPod ? WM_OUTER_MISSILE_SIDE_PX : WM_INNER_MISSILE_SIDE_PX) * side;
        double upPx = outerPod ? WM_OUTER_MISSILE_UP_PX : WM_INNER_MISSILE_UP_PX;
        return entityFeetPos.add(computeModelLocalOffsetFromFeet(yawDegrees, pitchDegrees, entityScale, fwdPx, sidePx, upPx));
    }

    /**
     * 计算抛弹口相对实体脚底的世界坐标偏移（用于发射独立抛洒黄铜弹壳）。
     */
    public static Vec3 computeShellEjectionOffset(float yawDegrees,
                                                  float pitchDegrees,
                                                  double sideSign,
                                                  float entityScale) {
        return computeModelLocalOffsetFromFeet(
                yawDegrees, pitchDegrees, entityScale,
                EJECT_PORT_FORWARD_PX, EJECT_PORT_SIDE_PX * sideSign, EJECT_PORT_UP_PX);
    }

    /**
     * 兼容旧签名的安全出弹口计算入口（内部使用校准后的模型像素比例）。
     */
    public static Vec3 computeSafeMuzzlePosition(Vec3 pivot,
                                                 Vec3 aimPoint,
                                                 Vec3 direction,
                                                 Vec3 right,
                                                 double sideSign,
                                                 float scale) {
        float safeScale = Math.max(0.05F, scale);
        double px = MODEL_PIXEL_TO_BLOCK * safeScale;
        Vec3 dirNorm = clampDirectionPitch(direction);
        Vec3 up = right.cross(dirNorm);
        Vec3 safeUp = up.lengthSqr() > 1.0E-6D ? up.normalize() : new Vec3(0.0D, 1.0D, 0.0D);

        double fullForward = MUZZLE_FORWARD_PX * px;
        double dist = pivot.distanceTo(aimPoint);
        double pullBackThreshold = fullForward + 0.35D * safeScale;
        if (dist <= 0.45D * safeScale) {
            return pivot;
        }
        double forwardDist = dist < pullBackThreshold
                ? Math.max(0.0D, dist - 0.35D * safeScale)
                : fullForward;
        double sideFactor = dist < pullBackThreshold
                ? Mth.clamp((dist - 0.45D * safeScale) / Math.max(0.1D, pullBackThreshold - 0.45D * safeScale), 0.0D, 1.0D)
                : 1.0D;
        return pivot
                .add(dirNorm.scale(forwardDist))
                .add(right.scale(MUZZLE_SIDE_PX * sideSign * px * sideFactor))
                .add(safeUp.scale(MUZZLE_UP_PX * px));
    }

    /**
     * 将俯仰角钳制在合法几何区间 {@code [-90°, +90°]} 内（全向无限制）。
     */
    public static float clampPitch(float pitchDegrees) {
        return Mth.clamp(pitchDegrees, -MAX_PITCH_DEGREES, MAX_PITCH_DEGREES);
    }

    /**
     * 归一化任意三维射击方向向量（全向无俯仰角限制，直接保留三维瞄准方向）。
     */
    public static Vec3 clampDirectionPitch(Vec3 direction) {
        double len = direction.length();
        if (len < 1.0E-6D) {
            return new Vec3(0.0D, 0.0D, 1.0D);
        }
        return direction.scale(1.0D / len);
    }
}
