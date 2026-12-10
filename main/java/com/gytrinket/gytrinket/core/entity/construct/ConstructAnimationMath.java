package com.gytrinket.gytrinket.core.entity.construct;

import net.minecraft.util.Mth;

/**
 * 构造体入场刚体机械传动展开动画与死亡碎裂消散动画的纯数学内核。
 * <p>
 * 入场动画严格遵循<strong>刚体位移传动 + 机械紧密咬合</strong>原则：
 * <ul>
 *   <li>所有部件保持 1:1 刚体比例（绝不压成薄片，绝不做果冻弹性缩放或回弹晃动）；</li>
 *   <li>采用工业直线传动梯形速度曲线（快启 → 匀速滑轨推进 → 液压急停死锁，严格单调无过冲）；</li>
 *   <li>通过「主滑轨直线外推 → 节拍停顿 → 垂直卡槽咬合归位」的阶梯式多段位移体现机械啮合感。</li>
 * </ul>
 * <p>
 * 坐标系约定（与 Minecraft {@code LivingEntityRenderer} 在 {@code scale(-1, -1, 1)} 与
 * {@code translate(0, -1.501, 0)} 之后的模型空间一致）：
 * <ul>
 *   <li>{@code +Y} 指向世界下方（重力方向），{@code -Y} 指向世界上方；</li>
 *   <li>长度单位为模型空间方块单位（1 单位 = 16 模型像素）。</li>
 * </ul>
 */
public final class ConstructAnimationMath {

    /** 构造体加入世界时的刚体机械传动展开时长（tick，约 1.10 秒，清晰展现多级传动与咬合节拍） */
    public static final float SPAWN_ANIM_DURATION_TICKS = 22.0F;

    /** 构造体死亡碎裂消散动画总时长（tick，与原版 1.00 秒一致） */
    public static final float DEATH_ANIM_DURATION_TICKS = 20.0F;

    /** 死亡第一阶段：核心失稳震颤与裂纹张开的进度终点 */
    public static final float DEATH_CRACK_END = 0.13F;

    private ConstructAnimationMath() {}

    /**
     * 不同构造体形态对应的刚体机械传动展开风格。
     */
    public enum SpawnStyle {
        /** 普通 / 突击无人机：外围模块先沿径向滑轨外推，再沿垂直/侧向卡槽咔哒咬合 */
        DRONE,
        /** 防御无人机：先横向滑出两侧发射臂，再垂直升起盾墙，最后前推咬合对齐 */
        DEFENSE_DRONE,
        /** 蜂群：四翼先沿机身纵轨前滑到位，再错峰刚体展开并卡紧翼根 */
        SWARM,
        /** 僚机：机首与尾推先沿纵轴滑出，再横展前掠双翼，最后向前卡入翼梁槽 */
        WINGMAN,
        /** 炮台：四足支腿斜向滑出着地 → 转盘立柱垂直升起旋锁 → 侧翼/核心展开 → 双管横移上轨前推锁死 */
        TURRET
    }

    /**
     * 构造体入场时的整体刚体底盘状态（严格无缩放形变，仅包含淡入、齿盘分度转角与核心通电亮闪）。
     */
    public record ChassisSpawnPose(
            float offsetX,
            float offsetY,
            float offsetZ,
            float rotXRad,
            float rotYRad,
            float rotZRad,
            float alpha,
            float glowIntensity,
            float whiteOverlay
    ) {
        public static final ChassisSpawnPose IDENTITY = new ChassisSpawnPose(
                0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F,
                1.0F, 1.0F, 0.0F
        );
    }

    /**
     * 单个刚体结构分块在机械传动展开中的纯位移与铰链转角（模型空间单位，严格保持 1:1 刚体比例）。
     */
    public record SpawnChunkPose(
            float offsetX,
            float offsetY,
            float offsetZ,
            float rotXRad,
            float rotYRad,
            float rotZRad
    ) {
        public static final SpawnChunkPose IDENTITY = new SpawnChunkPose(
                0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F
        );
    }

    /**
     * 炮台多级真实机械关节的刚体传动展开姿态（位移单位为模型像素，严格无任何缩放拉伸）：
     * <ol>
     *   <li>四足支腿沿 45° 斜向导轨刚体滑出并垂直下压锁紧地面；</li>
     *   <li>中央回转转盘沿垂直液压轴升起并 45° 分度旋锁；</li>
     *   <li>反应堆核心升起、前脊前伸、侧翼摇架/导弹翼/护盾先横向滑出再前推卡入；</li>
     *   <li>左右双轨炮管先横向卡上滑轨、再错峰直线前推到底死锁。</li>
     * </ol>
     */
    public record TurretSpawnPose(
            /** 四足斜向内收剩余位移（像素，0 表示已完全滑出到位） */
            float legRetractDiagPx,
            /** 四足下压锁地剩余抬升量（模型像素，负值表示尚未压落，0 表示已踩实地面） */
            float legDropOffsetY,
            /** 回转转盘垂直升起剩余位移（+Y 为收在底座内，0 为升到位） */
            float yawOffsetY,
            /** 回转转盘分度旋锁剩余转角（弧度） */
            float yawRotOffsetRad,
            /** 炮头俯仰收拢剩余角（弧度） */
            float headPitchOffsetRad,
            /** 侧翼/摇架/盾板横向内收剩余位移（像素） */
            float wingRetractX,
            /** 侧翼/摇架/盾板卡槽咬合前推剩余位移（像素，+Z 表示靠后未卡紧） */
            float wingLatchZ,
            /** 侧翼折叠剩余角（弧度） */
            float wingFoldRotRad,
            /** 反应堆核心垂直升起剩余位移（像素） */
            float coreOffsetY,
            /** 前脊直线前推剩余位移（像素） */
            float spineOffsetZ,
            /** 炮管横向卡上导轨的剩余位移（像素） */
            float barrelTrackOffsetX,
            /** 左炮管沿纵轨直线前推剩余位移（像素） */
            float leftBarrelOffsetZ,
            /** 右炮管沿纵轨直线前推剩余位移（像素） */
            float rightBarrelOffsetZ,
            float alpha,
            float glowIntensity,
            float whiteOverlay
    ) {
        public static final TurretSpawnPose IDENTITY = new TurretSpawnPose(
                0.0F, 0.0F,
                0.0F, 0.0F,
                0.0F,
                0.0F, 0.0F, 0.0F,
                0.0F,
                0.0F,
                0.0F,
                0.0F,
                0.0F,
                1.0F, 1.0F, 0.0F
        );
    }

    /**
     * 死亡动画的全局光效与预裂震颤采样。
     */
    public record DeathGlobalSample(
            float shudderX,
            float shudderY,
            float shudderZ,
            float whiteOverlay,
            float glowIntensity,
            float hullBrightness
    ) {
        public static final DeathGlobalSample ZERO = new DeathGlobalSample(
                0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F
        );
    }

    /**
     * 单个碎裂块在死亡动画中的三维位移、自转欧拉角、缩放与透明度采样（模型空间单位）。
     */
    public record DeathChunkSample(
            float dispX,
            float dispY,
            float dispZ,
            float rotXRad,
            float rotYRad,
            float rotZRad,
            float scale,
            float alpha,
            float glowAlpha
    ) {
        public static final DeathChunkSample IDENTITY = new DeathChunkSample(
                0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F,
                1.0F, 1.0F, 1.0F
        );
    }

    // ===== 通用进度与工业机械传动曲线 =====

    public static float clamp01(float value) {
        return Mth.clamp(value, 0.0F, 1.0F);
    }

    public static float subProgress(float t, float start, float end) {
        if (end <= start) {
            return t >= end ? 1.0F : 0.0F;
        }
        return clamp01((t - start) / (end - start));
    }

    public static float smoothstep(float u) {
        float c = clamp01(u);
        return c * c * (3.0F - 2.0F * c);
    }

    public static float easeOutCubic(float u) {
        float c = clamp01(u);
        float inv = 1.0F - c;
        return 1.0F - inv * inv * inv;
    }

    /**
     * 工业直线执行器梯形速度曲线（Trapezoidal Velocity Profile）：
     * <ul>
     *   <li>严格单调递增于 {@code [0, 1]}，绝无果冻过冲或往复回弹；</li>
     *   <li>前段快速起步、中段稳健匀速滑轨推进、末段干脆制动死锁。</li>
     * </ul>
     */
    public static float mechanicalRail(float u) {
        return trapezoidalProfile(u, 0.18F, 0.22F);
    }

    /**
     * 机械卡扣咬合曲线：更利落的短距扣紧到位曲线（严格单调无回弹，制动感更硬朗）。
     */
    public static float interlockLatch(float u) {
        return trapezoidalProfile(u, 0.12F, 0.14F);
    }

    private static float trapezoidalProfile(float u, float accelFrac, float decelFrac) {
        float c = clamp01(u);
        if (c <= 0.0F) return 0.0F;
        if (c >= 1.0F) return 1.0F;
        float cruiseVel = 1.0F / (1.0F - 0.5F * accelFrac - 0.5F * decelFrac);
        if (c < accelFrac) {
            return 0.5F * (cruiseVel / accelFrac) * c * c;
        }
        float decelStart = 1.0F - decelFrac;
        if (c <= decelStart) {
            return 0.5F * cruiseVel * accelFrac + cruiseVel * (c - accelFrac);
        }
        float rem = 1.0F - c;
        return 1.0F - 0.5F * (cruiseVel / decelFrac) * rem * rem;
    }

    /**
     * 根据客户端入场经过刻数计算归一化入场进度 {@code [0, 1]}。
     */
    public static float computeSpawnProgress(float elapsedTicks) {
        if (elapsedTicks <= 0.0F) {
            return 0.0F;
        }
        if (elapsedTicks >= SPAWN_ANIM_DURATION_TICKS) {
            return 1.0F;
        }
        return elapsedTicks / SPAWN_ANIM_DURATION_TICKS;
    }

    /**
     * 根据 {@code deathTime} 与 {@code partialTick} 计算归一化死亡进度 {@code [0, 1]}。
     */
    public static float computeDeathProgress(int deathTime, float partialTick) {
        if (deathTime <= 0) {
            return 0.0F;
        }
        float raw = ((float) deathTime + partialTick - 1.0F) / DEATH_ANIM_DURATION_TICKS;
        return clamp01(raw);
    }

    // ===== 入场刚体机械传动计算（纯位移 + 分度啮合，零缩放形变） =====

    /**
     * 计算构造体底盘在入场进度 {@code progress} 处的刚体淡入、分度旋转锁止与通电脉冲状态。
     */
    public static ChassisSpawnPose computeChassisSpawnPose(float progress, SpawnStyle style) {
        float t = clamp01(progress);
        if (t >= 1.0F) {
            return ChassisSpawnPose.IDENTITY;
        }

        float rotY = 0.0F;
        float rotZ = 0.0F;
        // 仅在必要时做干脆的齿轮分度归正，绝不做弹性摇晃
        switch (style) {
            case DRONE -> {
                // 无人机外框展开后做一次干脆的 30° 齿盘旋锁归位（0.36 -> 0.66）
                float indexRem = 1.0F - mechanicalRail(subProgress(t, 0.36F, 0.66F));
                rotY = (float) Math.toRadians(30.0D) * indexRem;
            }
            case SWARM -> {
                // 蜂群翼片滑出前保持 45° 收拢滚转，随后机械旋正（0.34 -> 0.66）
                float rollRem = 1.0F - mechanicalRail(subProgress(t, 0.34F, 0.66F));
                rotZ = (float) Math.toRadians(45.0D) * rollRem;
            }
            case DEFENSE_DRONE, WINGMAN, TURRET -> {
                // 防御盾/僚机/炮台底盘保持水平稳重，传动全由结构件多段位移完成
            }
        }

        // 前 9%（约 2 tick）干脆实体化，之后 100% 实心刚体展现机械传动
        float alpha = smoothstep(subProgress(t, 0.00F, 0.09F));
        // 末段咬合瞬间触发短暂克制的通电高亮（体现电路接通锁死）
        float lockPulse = computeLockFlashPulse(t, 0.90F, 0.09F);
        float glowIntensity = Mth.clamp(0.18F + 0.82F * mechanicalRail(subProgress(t, 0.14F, 0.88F)) + 0.25F * lockPulse, 0.0F, 1.20F);
        float whiteOverlay = 0.24F * lockPulse;

        return new ChassisSpawnPose(
                0.0F, 0.0F, 0.0F,
                0.0F, rotY, rotZ,
                alpha, glowIntensity, whiteOverlay
        );
    }

    /**
     * 计算飞行构造体单个刚体分块在多段机械传动中的正交滑轨位移与垂直卡槽咬合位移。
     * <p>
     * 严格不产生任何缩放形变，每个分块以 1:1 实心刚体沿两级正交导轨依次推进并咔哒咬合。
     *
     * @param progress  归一化入场进度 {@code [0, 1]}
     * @param style     构造体传动风格
     * @param relX      分块质心相对整体质心的模型空间 X 偏移
     * @param relY      分块质心相对整体质心的模型空间 Y 偏移（{@code -Y} 向上，{@code +Y} 向下）
     * @param relZ      分块质心相对整体质心的模型空间 Z 偏移（{@code -Z} 向前，{@code +Z} 向后）
     * @param normDist  分块到整体质心的归一化距离 {@code [0, 1]}
     * @param partIndex 分块索引
     */
    public static SpawnChunkPose computeSpawnChunkPose(float progress,
                                                       SpawnStyle style,
                                                       float relX, float relY, float relZ,
                                                       float normDist, int partIndex) {
        float t = clamp01(progress);
        if (t >= 1.0F) {
            return SpawnChunkPose.IDENTITY;
        }

        // 贴近核心的基准块（机身主骨架）保持不动，作为所有外围模块滑动咬合的刚性基准！
        if (normDist < 0.16F) {
            return SpawnChunkPose.IDENTITY;
        }

        float ox = 0.0F;
        float oy = 0.0F;
        float oz = 0.0F;
        float rotX = 0.0F;
        float rotY = 0.0F;
        float rotZ = 0.0F;

        switch (style) {
            case DEFENSE_DRONE -> {
                boolean isUpperShield = relY < -0.18F;
                if (isUpperShield) {
                    // 盾墙组件：阶段 2 垂直上推升起（0.36 -> 0.72），阶段 3 向前卡入锁槽（0.74 -> 0.94）
                    float liftRem = 1.0F - mechanicalRail(subProgress(t, 0.36F, 0.72F));
                    float latchRem = 1.0F - interlockLatch(subProgress(t, 0.74F, 0.94F));
                    oy = Math.max(0.32F, -relY * 0.78F) * liftRem;
                    oz = 0.18F * latchRem;
                } else {
                    // 两侧发射臂：阶段 1 横向滑轨外推（0.05 -> 0.44），阶段 3 垂直微降咬合卡扣（0.72 -> 0.92）
                    float slideRem = 1.0F - mechanicalRail(subProgress(t, 0.05F, 0.44F));
                    float latchRem = 1.0F - interlockLatch(subProgress(t, 0.72F, 0.92F));
                    ox = -relX * 0.76F * slideRem;
                    oz = -relZ * 0.45F * slideRem;
                    oy = 0.11F * latchRem;
                }
            }
            case SWARM -> {
                // 蜂群四翼：阶段 1 沿机身纵轨前滑到位（0.05 -> 0.38）
                float railZRem = 1.0F - mechanicalRail(subProgress(t, 0.05F, 0.38F));
                // 阶段 2 上下两对翼错峰沿径向滑出并机械铰链展开（0.40 -> 0.74 / 0.48 -> 0.82）
                boolean upperPair = relY < 0.0F;
                float s2Start = upperPair ? 0.40F : 0.48F;
                float s2End = upperPair ? 0.74F : 0.82F;
                float deployRem = 1.0F - mechanicalRail(subProgress(t, s2Start, s2End));
                // 阶段 3 翼根向内微扣锁死（0.82 -> 0.96）
                float latchRem = 1.0F - interlockLatch(subProgress(t, 0.82F, 0.96F));

                ox = -relX * 0.70F * deployRem;
                oy = -relY * 0.70F * deployRem;
                oz = 0.32F * railZRem + 0.07F * latchRem;
                float sideSign = relX >= 0.0F ? 1.0F : -1.0F;
                rotZ = -sideSign * 0.42F * deployRem;
            }
            case WINGMAN -> {
                boolean isWing = Math.abs(relX) > Math.abs(relZ) * 0.85F;
                if (!isWing) {
                    // 机首与尾推：阶段 1 沿纵轴导轨相背滑出（0.05 -> 0.40），阶段 3 竖向微锁（0.74 -> 0.92）
                    float railZRem = 1.0F - mechanicalRail(subProgress(t, 0.05F, 0.40F));
                    float latchRem = 1.0F - interlockLatch(subProgress(t, 0.74F, 0.92F));
                    oz = -relZ * 0.72F * railZRem;
                    ox = -relX * 0.30F * railZRem;
                    oy = (relZ < 0.0F ? 0.09F : -0.09F) * latchRem;
                } else {
                    // 前掠双翼：阶段 2 沿重型翼梁横向滑出（0.36 -> 0.72），阶段 3 向前推入翼梁卡槽咬合（0.72 -> 0.95）
                    float railXRem = 1.0F - mechanicalRail(subProgress(t, 0.36F, 0.72F));
                    float latchZRem = 1.0F - interlockLatch(subProgress(t, 0.72F, 0.95F));
                    ox = -relX * 0.78F * railXRem;
                    oz = 0.28F * latchZRem;
                }
            }
            case DRONE, TURRET -> {
                // 无人机 6 组外围模块按主轴分两段滑轨展开，再由第三段垂直卡槽精准咬合：
                float absX = Math.abs(relX);
                float absY = Math.abs(relY);
                float absZ = Math.abs(relZ);
                boolean isVerticalRing = absY >= Math.max(absX, absZ) * 0.72F;

                if (!isVerticalRing) {
                    // 阶段 1：四向侧臂先沿主水平导轨直线外推（0.05 -> 0.42），阶段 3 沿正交侧向卡槽咔哒咬合（0.72 -> 0.94）
                    float primaryRem = 1.0F - mechanicalRail(subProgress(t, 0.05F, 0.42F));
                    float latchRem = 1.0F - interlockLatch(subProgress(t, 0.72F, 0.94F));
                    if (absX >= absZ) {
                        ox = -relX * 0.78F * primaryRem;
                        oz = (relX >= 0.0F ? 0.11F : -0.11F) * latchRem;
                    } else {
                        oz = -relZ * 0.78F * primaryRem;
                        ox = (relZ >= 0.0F ? -0.11F : 0.11F) * latchRem;
                    }
                    oy = -relY * 0.40F * primaryRem;
                } else {
                    // 阶段 2：上下装甲框沿垂直导轨分开（0.36 -> 0.70），阶段 3 横向推入卡槽咬合（0.74 -> 0.96）
                    float vertRem = 1.0F - mechanicalRail(subProgress(t, 0.36F, 0.70F));
                    float latchRem = 1.0F - interlockLatch(subProgress(t, 0.74F, 0.96F));
                    oy = -relY * 0.80F * vertRem;
                    float dirSign = (partIndex % 2 == 0) ? 1.0F : -1.0F;
                    ox = dirSign * 0.11F * latchRem;
                    oz = -relZ * 0.35F * vertRem;
                }
            }
        }

        return new SpawnChunkPose(ox, oy, oz, rotX, rotY, rotZ);
    }

    /**
     * 计算炮台四阶段纯刚体机械传动展开姿态（全程零缩放形变）：
     * <ol>
     *   <li>阶段 1（0.03 → 0.30）：四足机械支腿沿 45° 导轨向外滑出，并在 0.24 → 0.34 垂直下压踩实锁地；</li>
     *   <li>阶段 2（0.26 → 0.56）：中央回转立柱沿垂直液压轨升起，并在 0.42 → 0.58 完成 45° 齿盘旋锁；</li>
     *   <li>阶段 3（0.48 → 0.78）：核心升起、前脊前推，两侧摇架/导弹翼/盾板先横向滑出再前推卡入咬合槽；</li>
     *   <li>阶段 4（0.68 → 0.97）：双轨炮管先横向卡上导轨（0.68 → 0.79），随后左右炮管错峰直线前推到底死锁。</li>
     * </ol>
     */
    public static TurretSpawnPose computeTurretSpawnPose(float progress) {
        float t = clamp01(progress);
        if (t >= 1.0F) {
            return TurretSpawnPose.IDENTITY;
        }

        // 阶段 1：四足支腿斜向滑出 + 垂直下压锁地
        float legSlideRem = 1.0F - mechanicalRail(subProgress(t, 0.03F, 0.26F));
        float legDropRem = 1.0F - interlockLatch(subProgress(t, 0.23F, 0.33F));
        float legRetractDiagPx = 3.8F * legSlideRem;
        float legDropOffsetY = -1.2F * legDropRem; // -Y 为略微悬起，咬合后落回 0 压紧地面

        // 阶段 2：中央回转台垂直液压升起 + 45° 齿轮分度旋锁
        float yawLiftRem = 1.0F - mechanicalRail(subProgress(t, 0.26F, 0.50F));
        float yawIndexRem = 1.0F - interlockLatch(subProgress(t, 0.44F, 0.58F));
        float yawOffsetY = 5.4F * yawLiftRem;
        float yawRotOffsetRad = (float) Math.toRadians(45.0D) * yawIndexRem;

        // 阶段 3：炮头回正 + 核心升起 + 前脊伸出 + 两侧摇架/导弹翼/护盾两段滑轨咬合
        float headPitchRem = 1.0F - mechanicalRail(subProgress(t, 0.42F, 0.66F));
        float headPitchOffsetRad = (float) Math.toRadians(22.0D) * headPitchRem;

        float coreLiftRem = 1.0F - mechanicalRail(subProgress(t, 0.46F, 0.70F));
        float coreOffsetY = 3.2F * coreLiftRem;

        float spineRem = 1.0F - mechanicalRail(subProgress(t, 0.52F, 0.76F));
        float spineOffsetZ = 5.2F * spineRem;

        float wingSlideXRem = 1.0F - mechanicalRail(subProgress(t, 0.48F, 0.70F));
        float wingLatchZRem = 1.0F - interlockLatch(subProgress(t, 0.68F, 0.80F));
        float wingRetractX = 4.2F * wingSlideXRem;
        float wingLatchZ = 2.4F * wingLatchZRem;
        float wingFoldRotRad = (float) Math.toRadians(28.0D) * wingSlideXRem;

        // 阶段 4：双轨炮管先横向卡上滑轨，再左右错峰直线前推锁死
        float trackAlignRem = 1.0F - interlockLatch(subProgress(t, 0.66F, 0.77F));
        float barrelTrackOffsetX = 1.8F * trackAlignRem;

        float leftBarrelRem = 1.0F - mechanicalRail(subProgress(t, 0.74F, 0.91F));
        float rightBarrelRem = 1.0F - mechanicalRail(subProgress(t, 0.80F, 0.97F));
        float leftBarrelOffsetZ = 10.5F * leftBarrelRem;
        float rightBarrelOffsetZ = 10.5F * rightBarrelRem;

        float alpha = smoothstep(subProgress(t, 0.00F, 0.09F));
        float lockPulse = computeLockFlashPulse(t, 0.94F, 0.07F);
        float glowIntensity = Mth.clamp(0.16F + 0.84F * mechanicalRail(subProgress(t, 0.16F, 0.90F)) + 0.25F * lockPulse, 0.0F, 1.20F);
        float whiteOverlay = 0.22F * lockPulse;

        return new TurretSpawnPose(
                legRetractDiagPx, legDropOffsetY,
                yawOffsetY, yawRotOffsetRad,
                headPitchOffsetRad,
                wingRetractX, wingLatchZ, wingFoldRotRad,
                coreOffsetY,
                spineOffsetZ,
                barrelTrackOffsetX,
                leftBarrelOffsetZ,
                rightBarrelOffsetZ,
                alpha, glowIntensity, whiteOverlay
        );
    }

    private static float computeLockFlashPulse(float t, float peakCenter, float halfWidth) {
        float dist = Math.abs(t - peakCenter);
        if (dist >= halfWidth) {
            return 0.0F;
        }
        float norm = 1.0F - dist / halfWidth;
        return norm * norm;
    }

    // ===== 死亡碎裂消散动画计算 =====

    /**
     * 计算死亡动画的全局过载闪光、预裂高频震颤与能量断电闪烁。
     */
    public static DeathGlobalSample computeDeathGlobal(float progress, long seed) {
        float t = clamp01(progress);
        if (t <= 0.0F) {
            return DeathGlobalSample.ZERO;
        }

        // 阶段 1 预裂高频震颤（0.00 -> 0.16 快速衰减）
        float shudderX = 0.0F;
        float shudderY = 0.0F;
        float shudderZ = 0.0F;
        if (t < 0.18F) {
            float env = 1.0F - (t / 0.18F);
            float amp = 0.028F * env;
            float phase = (seed & 0xFF) * 0.17F;
            shudderX = Mth.sin(t * 145.0F + phase) * amp;
            shudderY = Mth.cos(t * 172.0F + phase * 1.3F) * amp * 0.8F;
            shudderZ = Mth.sin(t * 128.0F + phase * 2.1F) * amp;
        }

        // 核心失稳过载白光（在 t ≈ 0.09 裂开瞬间最亮，t = 0.26 退净，让碎块显露真实金属质感）
        float whiteOverlay;
        if (t < 0.09F) {
            whiteOverlay = 0.92F * easeOutCubic(t / 0.09F);
        } else if (t < 0.26F) {
            float cool = (t - 0.09F) / 0.17F;
            whiteOverlay = 0.92F * (1.0F - cool) * (1.0F - cool);
        } else {
            whiteOverlay = 0.0F;
        }

        // 自发光层断电闪烁衰减（t = 0.62 前彻底熄灭）
        float glowIntensity;
        if (t < 0.08F) {
            glowIntensity = 1.0F + 0.35F * (t / 0.08F);
        } else if (t < 0.62F) {
            float u = (t - 0.08F) / 0.54F;
            float baseDecay = (1.0F - u) * (1.0F - u);
            float flicker = 0.62F + 0.38F * Mth.sin(t * 92.0F + (seed & 0x3F)) * Mth.cos(t * 51.0F);
            glowIntensity = clamp01(baseDecay * Mth.clamp(flicker, 0.15F, 1.15F));
        } else {
            glowIntensity = 0.0F;
        }

        // 外壳随断电与碎裂轻微焦暗冷却（1.0 -> 0.72）
        float hullBrightness = Mth.lerp(smoothstep(subProgress(t, 0.14F, 0.88F)), 1.0F, 0.72F);

        return new DeathGlobalSample(shudderX, shudderY, shudderZ, whiteOverlay, glowIntensity, hullBrightness);
    }

    /**
     * 计算单个碎裂块在死亡进度 {@code progress} 处的爆炸分离位移、翻滚自转、收缩与淡出透明度。
     * <p>
     * 严格保证：{@code progress == 0} 时返回精确恒等变换（无死亡瞬间跳变），
     * {@code progress >= 1} 时 {@code alpha == 0}（彻底消失）。
     */
    public static DeathChunkSample computeDeathChunk(float progress,
                                                     float dirX, float dirY, float dirZ,
                                                     float burstRange, float upImpulse, float gravity,
                                                     float spinX, float spinY, float spinZ,
                                                     float fadeDelay, float globalGlow) {
        float t = clamp01(progress);
        if (t <= 0.0F) {
            return DeathChunkSample.IDENTITY;
        }

        // 阶段 1：裂纹微张（0 -> DEATH_CRACK_END）
        float crackFactor = smoothstep(subProgress(t, 0.0F, DEATH_CRACK_END));
        float crackDist = 0.065F * Math.max(0.45F, burstRange) * crackFactor;

        // 阶段 2：爆炸分离 + 空气阻力减速 + 抛物线重力 + 绕自身质心翻滚
        float dt = subProgress(t, DEATH_CRACK_END, 1.0F);
        float radialBurst = burstRange * (1.0F - (float) Math.exp(-3.2D * dt));
        float totalRadial = crackDist + radialBurst;

        // 模型空间中 -Y 为向上，+Y 为向下
        float popUpY = -upImpulse * (1.0F - (float) Math.exp(-4.6D * dt));
        float gravityY = 0.5F * gravity * dt * dt;

        float dispX = dirX * totalRadial;
        float dispY = dirY * totalRadial + popUpY + gravityY;
        float dispZ = dirZ * totalRadial;

        // 角阻力减速翻滚（初速快、末段自然放缓）
        float spinCurve = 0.08F * crackFactor + (dt - 0.22F * dt * dt) / 0.78F;
        float rotX = spinX * spinCurve;
        float rotY = spinY * spinCurve;
        float rotZ = spinZ * spinCurve;

        // 阶段 3：错峰淡出与收缩消散
        float clampedDelay = Mth.clamp(fadeDelay, 0.0F, 0.14F);
        float fadeStart = 0.56F + clampedDelay;
        float fadeEnd = Math.min(1.0F, fadeStart + 0.30F);
        float fadeU = subProgress(t, fadeStart, fadeEnd);

        float alpha = t >= 1.0F ? 0.0F : clamp01(1.0F - (float) Math.pow(fadeU, 1.65D));
        float scale = 1.0F - 0.84F * (float) Math.pow(fadeU, 2.0D);
        float glowAlpha = clamp01(alpha * globalGlow);

        return new DeathChunkSample(
                dispX, dispY, dispZ,
                rotX, rotY, rotZ,
                Math.max(0.08F, scale),
                alpha,
                glowAlpha
        );
    }

    // ===== 无人机 / 僚机开火后坐力攻击动画（类似炮台后坐，不抛洒弹壳） =====

    public static final float DRONE_ATTACK_RECOIL_PEAK_TICKS = 0.70F;
    public static final float DRONE_ATTACK_RECOIL_DURATION_TICKS = 4.2F;

    public static final float WINGMAN_ATTACK_RECOIL_PEAK_TICKS = 0.85F;
    public static final float WINGMAN_ATTACK_RECOIL_DURATION_TICKS = 5.6F;

    /**
     * 计算构造体开火后的瞬时后坐力因子 {@code [0, 1]}：
     * {@code [0, peakTicks]} 迅速推至 1.0，{@code (peakTicks, durationTicks)} 按平方阻尼平滑复位至 0。
     */
    public static float computeAttackRecoilFactor(float ticksSinceAttack, float peakTicks, float durationTicks) {
        if (ticksSinceAttack < 0.0F || ticksSinceAttack >= durationTicks || durationTicks <= 0.0F) {
            return 0.0F;
        }
        if (peakTicks > 0.0F && ticksSinceAttack <= peakTicks) {
            return ticksSinceAttack / peakTicks;
        }
        float remainSpan = Math.max(1.0E-4F, durationTicks - Math.max(0.0F, peakTicks));
        float t = clamp01((ticksSinceAttack - Math.max(0.0F, peakTicks)) / remainSpan);
        float inv = 1.0F - t;
        return inv * inv;
    }
}
