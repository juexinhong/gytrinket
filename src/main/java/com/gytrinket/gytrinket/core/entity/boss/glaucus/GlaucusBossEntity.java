package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.InvincibilityMarkerManager;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.entity.construct.IConstructEntity;
import com.gytrinket.gytrinket.core.explosion.EnergyWaveExplosion;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.projectile.MultipartHitScan;
import com.gytrinket.gytrinket.core.sound.ModSounds;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 蓝龙（Glaucus）Boss 实体。
 * <p>
 * 忠实还原《新星漂移》（Nova Drift）中蓝龙（{@code oGlaucus}）的无狂暴四阶段循环战斗逻辑：
 * <ol>
 *   <li>{@link #PHASE_MAELSTROM}（175 tick = 8.75s，原版 525 帧）：慢速绕飞（{@code enemyCirclePlayer}），
 *       在口前蓄力 120 tick（6.0s）凝聚追踪漩涡并释放（释放后持续追踪并渐缩 ~50s）；</li>
 *   <li>{@link #PHASE_BARRAGE}（175 tick = 8.75s，原版 525 帧）：中高速绕飞，全部 28 节体节按波次依次蓄力 50 tick，
 *       每节向体节朝向左右 {@code ±45°} 同时发射 2 枚先慢后快的半追踪飞镖（共 56 枚）；</li>
 *   <li>{@link #PHASE_VENOM}（175 tick = 8.75s，原版 525 帧）：直追玩家（{@code enemyHuntPlayer}），
 *       每次喷吐遵循「对准玩家 -> 明显减速蓄力 -> 喷射蛇形火焰弹群 -> 恢复高速游弋」节奏；</li>
 *   <li>{@link #PHASE_CONGLOBULATE}（250 tick = 12.5s，原版 750 帧）：飞向战场中央盘旋（{@code enemySwirl}），
 *       速度线性拉升（{@code 0.60 -> 1.24} 格/tick）同时转向率线性降低（{@code 10.8° -> 2.25°}/tick），
 *       从紧致中心盘环自然甩开为横扫全场的超高速大螺旋。</li>
 * </ol>
 * 全身 15 个多体节受击部位与前后两对悬浮鳍均能撞伤生物，击退随速度变化。
 */
public class GlaucusBossEntity extends Monster {

    public static final int PHASE_ENTRANCE = GlaucusKinematics.PHASE_ENTRANCE;
    public static final int PHASE_IDLE = -1;
    public static final int PHASE_MAELSTROM = 0;
    public static final int PHASE_BARRAGE = 1;
    public static final int PHASE_VENOM = 2;
    public static final int PHASE_CONGLOBULATE = 3;
    public static final int COMBAT_PHASE_COUNT = 4;
    public static final double TARGET_RANGE = 120.0D;
    public static final int ENTRANCE_MAX_TICKS = 180;
    public static final double ENTRANCE_ARRIVAL_RADIUS = 32.0D;
    private static final double ENTRANCE_SOUND_RADIUS = 72.0D;
    public static final double ENTRANCE_SPEED = GlaucusKinematics.ENTRANCE_MAX_SPEED;
    private static final double VENOM_AIM_TURN_MULTIPLIER = 0.65D;
    private static final double CONTACT_KNOCKBACK_MULTIPLIER = 2.0D * 0.65D;

    /** 原版四阶段时长（MC tick，按 60fps = 3 帧/tick 精确折算：525 / 525 / 525 / 750 帧） */
    public static final int MAELSTROM_DURATION_TICKS = 175;
    public static final int BARRAGE_DURATION_TICKS = 175;
    public static final int VENOM_DURATION_TICKS = 175;
    public static final int CONGLOBULATE_DURATION_TICKS = 250;

    /** 原版 Barrage 每节蓄力 150 帧（50 tick），冷却起点 30 + i * 10 帧（10 + round(i * 10/3) tick） */
    public static final int BARRAGE_SEG_CHARGE_TICKS = 50;
    public static final int BARRAGE_SHOTS_PER_SEGMENT = 2;
    public static final double BARRAGE_ANGLE_OFFSET_DEG = 45.0D;

    /** Venom 阶段「对准 -> 减速 -> 发射 -> 恢复移动」周期参数 */
    public static final int VENOM_INITIAL_APPROACH_TICKS = 18;
    public static final int VENOM_CYCLE_TICKS = 38;
    public static final int VENOM_FIRE_SUB_START = 22;
    public static final int VENOM_FIRE_SUB_END = 24;   // 连续 3 tick 每 tick 9 枚 = 27 枚蛇形火焰弹（原版 shotCount=30）
    public static final int VENOM_MAX_VOLLEYS = 4;
    public static final double VENOM_CRUISE_SPEED = GlaucusKinematics.VENOM_CRUISE_SPEED;

    /** Conglobulate（中心螺旋盘旋）速度上升与转向衰减参数（原版 390 帧 / 540 帧） */
    public static final int CONGLOBULATE_SPEED_RAMP_TICKS = 130;
    public static final int CONGLOBULATE_ROT_RAMP_TICKS = 180;
    public static final double CONGLOBULATE_SPEED_MIN = GlaucusKinematics.CONGLOBULATE_SPEED_MIN;
    public static final double CONGLOBULATE_SPEED_MAX = GlaucusKinematics.CONGLOBULATE_SPEED_MAX;
    public static final double CONGLOBULATE_ROT_MAX_DEG = 10.8D;
    public static final double CONGLOBULATE_ROT_MIN_DEG = 2.25D;

    private static final EntityDataAccessor<Integer> DATA_PHASE =
            SynchedEntityData.defineId(GlaucusBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PHASE_TICKS =
            SynchedEntityData.defineId(GlaucusBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<UUID>> DATA_BOSS_BAR_ID =
            SynchedEntityData.defineId(GlaucusBossEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    private static final int[] HITBOX_SEGMENT_INDICES = {
            0, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24, 26
    };

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            this.getDisplayName(), BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS);

    private final GlaucusKinematics.NodePose headPose = new GlaucusKinematics.NodePose();
    private final GlaucusKinematics.NodePose[] segments = new GlaucusKinematics.NodePose[GlaucusKinematics.SEGMENT_COUNT];
    private final GlaucusKinematics.TrailHistory trailHistory = new GlaucusKinematics.TrailHistory();
    private final GlaucusPartEntity headPart;
    private final GlaucusPartEntity[] segmentParts;
    private final GlaucusPartEntity[] bodyParts;
    private final FinHitboxPair foreFinParts;
    private final FinHitboxPair hindFinParts;
    private final GlaucusPartEntity[] allParts;
    private boolean chainInitialized = false;

    // 服务端 AI 状态
    private int phaseTicks = 0;
    private int orbitDirection = 1;
    private Vec3 homeAnchor = Vec3.ZERO;
    private boolean homeAnchorSet = false;
    @Nullable
    private Vec3 conglobulateAnchor;
    private int venomFireLockVolley = -1;
    private float venomFireAnchorYaw = 0.0F;
    private float venomFireAnchorPitch = 0.0F;
    private double venomYawRateDeg = 0.0D;
    private double venomPitchRateDeg = 0.0D;
    @Nullable
    private UUID activeChargingMaelstromUuid;
    @Nullable
    private UUID entranceInitiatorUuid;
    private float currentRoll = 0.0F;
    private float bodyYawSmooth = 0.0F;
    private float bodyPitchSmooth = 0.0F;
    private int clientVisualPhase = PHASE_IDLE;
    private int clientPrevPhaseTicks;
    private int clientPhaseTicks;
    private float prevForeFinSweepDelta = 0.0F;
    private float foreFinSweepDelta = 0.0F;
    private float prevForeFinSpread = 1.0F;
    private float foreFinSpread = 1.0F;
    private float prevHindFinSweepDelta = 0.0F;
    private float hindFinSweepDelta = 0.0F;
    private float prevHindFinSpread = 1.0F;
    private float hindFinSpread = 1.0F;
    private float prevFinDiscSpin = 0.0F;
    private float finDiscSpin = 0.0F;
    // 客户端速度引导平滑飞行状态（替代 LivingEntity lerpSteps=3 避免包抖动导致的时快时慢）
    private Vec3 clientNetPos = Vec3.ZERO;
    private float clientNetYaw = 0.0F;
    private float clientNetPitch = 0.0F;
    private boolean clientHasNetPose = false;
    private boolean clientPacketReceived = false;
    private int clientTicksWithoutPacket = 0;
    private Vec3 clientSyncedVelocity = Vec3.ZERO;
    private boolean clientHasSyncedVelocity = false;
    @Nullable
    private Vec3 clientLastNetPos;
    private final GlaucusKinematics.AreaDamageGuard areaDamageGuard = new GlaucusKinematics.AreaDamageGuard();
    private final Map<UUID, Integer> contactCooldowns = new HashMap<>();
    private final Map<UUID, GlaucusKinematics.PlayerMotion> playerMotions = new HashMap<>();
    // 配置属性同步状态：仅在配置变化时更新属性，并按比例保留当前生命值
    private boolean configAttributesApplied = false;
    private double appliedConfigMaxHealth = Double.NaN;
    private double appliedConfigAttackDamage = Double.NaN;
    private double previousMaxHealthForConfig = Double.NaN;
    private float pendingRestoredHealth = Float.NaN;
    private final GlaucusFinLayout.FinMotion foreMotion = new GlaucusFinLayout.FinMotion();
    private final GlaucusFinLayout.FinMotion hindMotion = new GlaucusFinLayout.FinMotion();
    private final TargetingConditions activeTargetConditions =
            TargetingConditions.forCombat().ignoreLineOfSight().ignoreInvisibilityTesting();

    public GlaucusBossEntity(EntityType<? extends GlaucusBossEntity> type, Level level) {
        super(type, level);
        this.xpReward = 250;
        this.noPhysics = true;
        this.setNoGravity(true);

        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            this.segments[i] = new GlaucusKinematics.NodePose();
        }

        List<GlaucusPartEntity> partList = new ArrayList<>();
        float hitboxScale = GlaucusKinematics.HITBOX_SCALE;
        this.headPart = new GlaucusPartEntity(this, "head", GlaucusKinematics.PartKind.HEAD, -1,
                1.95F * GlaucusKinematics.WORLD_SCALE * hitboxScale,
                1.35F * GlaucusKinematics.WORLD_SCALE * hitboxScale);
        partList.add(this.headPart);

        this.segmentParts = new GlaucusPartEntity[HITBOX_SEGMENT_INDICES.length];
        this.bodyParts = new GlaucusPartEntity[1 + HITBOX_SEGMENT_INDICES.length];
        this.bodyParts[0] = this.headPart;

        for (int idx = 0; idx < HITBOX_SEGMENT_INDICES.length; idx++) {
            int segIdx = HITBOX_SEGMENT_INDICES[idx];
            float rel = GlaucusKinematics.segmentRelScale(segIdx);
            float w = Math.max(0.65F, 1.90F * GlaucusKinematics.WORLD_SCALE * rel) * hitboxScale;
            float h = Math.max(0.55F, 1.15F * GlaucusKinematics.WORLD_SCALE * rel) * hitboxScale;
            GlaucusPartEntity part = new GlaucusPartEntity(this, "seg_" + segIdx,
                    GlaucusKinematics.PartKind.SEGMENT, segIdx, w, h);
            this.segmentParts[idx] = part;
            this.bodyParts[idx + 1] = part;
            partList.add(part);
        }

        this.foreFinParts = buildFinHitboxPair("fore", GlaucusFinLayout.FORE, partList,
                new FinBladeSpec[]{
                        new FinBladeSpec(1, 3, 0.48D, 2.94F, 1.38F),
                        new FinBladeSpec(5, 7, 0.48D, 2.94F, 1.38F)
                });
        this.hindFinParts = buildFinHitboxPair("hind", GlaucusFinLayout.HIND, partList,
                new FinBladeSpec[]{
                        new FinBladeSpec(2, 3, 0.46D, 2.52F, 1.14F)
                });
        this.allParts = partList.toArray(GlaucusPartEntity[]::new);
        this.setId(ENTITY_COUNTER.getAndAdd(this.allParts.length + 1) + 1);
        if (!level.isClientSide) {
            this.entityData.set(DATA_BOSS_BAR_ID, Optional.of(this.bossEvent.getId()));
        }
    }

    private FinHitboxPair buildFinHitboxPair(String prefix, GlaucusFinLayout layout,
                                             List<GlaucusPartEntity> out, FinBladeSpec[] bladeSpecs) {
        GlaucusPartEntity[] palms = new GlaucusPartEntity[2];
        List<List<FinBladeSample>> bladeSamplesBySide = new ArrayList<>(2);
        String[] sideTags = {"l", "r"};
        float hitboxScale = GlaucusKinematics.HITBOX_SCALE;
        for (int s = 0; s < 2; s++) {
            GlaucusPartEntity palm = new GlaucusPartEntity(this,
                    prefix + "_fin_palm_" + sideTags[s],
                    GlaucusKinematics.PartKind.FIN_PALM, layout.segment(),
                    layout.palmHitboxWidth() * hitboxScale, layout.palmHitboxHeight() * hitboxScale);
            palms[s] = palm;
            out.add(palm);

            List<FinBladeSample> sideSamples = new ArrayList<>(bladeSpecs.length);
            for (int b = 0; b < bladeSpecs.length; b++) {
                FinBladeSpec spec = bladeSpecs[b];
                GlaucusPartEntity blade = new GlaucusPartEntity(this,
                        prefix + "_fin_" + sideTags[s] + "_blade_" + b,
                        GlaucusKinematics.PartKind.FIN_FINGER, layout.segment(),
                        spec.width() * hitboxScale, spec.height() * hitboxScale);
                out.add(blade);
                sideSamples.add(new FinBladeSample(blade, spec.fingerA(), spec.fingerB(), spec.lerpT()));
            }
            bladeSamplesBySide.add(sideSamples);
        }
        return new FinHitboxPair(palms, bladeSamplesBySide);
    }

    private record FinBladeSpec(int fingerA, int fingerB, double lerpT, float width, float height) {}

    private record FinBladeSample(GlaucusPartEntity part, int fingerA, int fingerB, double lerpT) {}

    private record FinHitboxPair(GlaucusPartEntity[] palms, List<List<FinBladeSample>> bladeSamplesBySide) {}

    public static final double MAX_HEALTH = 600.0D;

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.ARMOR, 8.0D)
                .add(Attributes.ATTACK_DAMAGE, GlaucusKinematics.BASE_ATTACK_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.55D * GlaucusKinematics.GLOBAL_SPEED_MULTIPLIER)
                .add(Attributes.FOLLOW_RANGE, TARGET_RANGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    /** 取当前近战伤害属性（含力量/虚弱等外部修饰符）换算出的全部伤害倍率 */
    public float getDamageOutputMultiplier() {
        return GlaucusKinematics.computeDamageOutputMultiplier(this.getAttributeValue(Attributes.ATTACK_DAMAGE));
    }

    /**
     * 将 COMMON 配置中的蓝龙最大生命值与基础近战伤害同步到实体属性。
     * 仅在配置变化时写入，修改最大生命值时按旧最大值下的生命比例保留当前生命值；
     * 近战伤害直接写入 ATTACK_DAMAGE 基础值，力量/虚弱等外部修饰符仍然正常叠加。
     */
    private void applyConfiguredAttributes() {
        double targetMaxHealth = Math.max(1.0D, Config.getGlaucusMaxHealth());
        double targetAttackDamage = Math.max(0.0D, Config.getGlaucusAttackDamage());

        boolean maxHealthChanged = !this.configAttributesApplied
                || Double.compare(this.appliedConfigMaxHealth, targetMaxHealth) != 0;
        if (maxHealthChanged) {
            AttributeInstance healthAttr = this.getAttribute(Attributes.MAX_HEALTH);
            if (healthAttr != null) {
                double oldMaxHealth = Double.isFinite(this.previousMaxHealthForConfig)
                        ? this.previousMaxHealthForConfig : this.getMaxHealth();
                float currentHealth = Float.isFinite(this.pendingRestoredHealth)
                        ? this.pendingRestoredHealth : this.getHealth();
                float healthRatio = oldMaxHealth > 0.0D
                        ? (float) Math.max(0.0D, Math.min(1.0D, currentHealth / oldMaxHealth))
                        : 1.0F;
                healthAttr.setBaseValue(targetMaxHealth);
                double newMaxHealth = this.getMaxHealth();
                float newHealth = (float) Math.max(0.0D, Math.min(newMaxHealth, newMaxHealth * healthRatio));
                this.setHealth(newHealth);
                this.previousMaxHealthForConfig = newMaxHealth;
            }
            this.pendingRestoredHealth = Float.NaN;
            this.appliedConfigMaxHealth = targetMaxHealth;
        }

        boolean attackDamageChanged = !this.configAttributesApplied
                || Double.compare(this.appliedConfigAttackDamage, targetAttackDamage) != 0;
        if (attackDamageChanged) {
            AttributeInstance attackAttr = this.getAttribute(Attributes.ATTACK_DAMAGE);
            if (attackAttr != null) {
                attackAttr.setBaseValue(targetAttackDamage);
            }
            this.appliedConfigAttackDamage = targetAttackDamage;
        }
        this.configAttributesApplied = true;
    }

    // ===== 纯数学静态辅助（同时供运行时与 mechanicsRegression 校验） =====

    /** 原版四阶段固定循环顺序：0 (Maelstrom) -> 1 (Barrage) -> 2 (Venom) -> 3 (Conglobulate) -> 0 */
    public static int nextCombatPhase(int currentPhase) {
        return GlaucusKinematics.nextCombatPhase(currentPhase);
    }

    public static int phaseDurationTicks(int phase) {
        return GlaucusKinematics.phaseDurationTicks(phase);
    }

    /** 返回第 segIndex 节（0..27）在 Barrage 阶段开始蓄力的 tick */
    public static int barrageChargeStartTick(int segIndex) {
        return GlaucusKinematics.barrageChargeStartTick(segIndex);
    }

    /** 返回第 segIndex 节（0..27）在 Barrage 阶段发射双飞镖的 tick */
    public static int barrageFireTick(int segIndex) {
        return GlaucusKinematics.barrageFireTick(segIndex);
    }

    /**
     * 计算 Venom 阶段某 tick 的目标移速：
     * 清晰体现「对准玩家 -> 显著减速蓄力（0.50 -> 0.10） -> 喷射蛇形火焰 -> 加速恢复移动（0.10 -> 0.50）」。
     */
    public static double computeVenomTargetSpeed(int phaseTicks) {
        return GlaucusKinematics.computeVenomTargetSpeed(phaseTicks);
    }

    /**
     * 计算 Conglobulate（中心螺旋盘旋）阶段某 tick 的 {@code [targetSpeed, maxYawTurnDeg]}：
     * 速度线性从 {@code 0.60} 拉升至 {@code 1.24}，转向率线性从 {@code 10.8°/tick} 降至 {@code 2.25°/tick}。
     */
    public static double[] computeConglobulateKinematics(int phaseTicks) {
        return GlaucusKinematics.computeConglobulateKinematics(phaseTicks);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_PHASE, PHASE_IDLE);
        builder.define(DATA_PHASE_TICKS, 0);
        builder.define(DATA_BOSS_BAR_ID, Optional.empty());
    }

    public Optional<UUID> getBossBarId() {
        return this.entityData.get(DATA_BOSS_BAR_ID);
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        for (int i = 0; i < this.allParts.length; i++) {
            this.allParts[i].setId(id + i + 1);
        }
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public PartEntity<?>[] getParts() {
        return this.allParts;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    public boolean startRiding(Entity vehicle, boolean force) {
        return false;
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    // Only the flight controller writes velocity or advances the boss's position on the server.
    @Override
    public void setDeltaMovement(Vec3 movement) {
    }

    @Override
    public void lerpMotion(double x, double y, double z) {
        if (this.level().isClientSide) {
            this.clientSyncedVelocity = new Vec3(x, y, z);
            this.clientHasSyncedVelocity = true;
        }
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (!this.level().isClientSide) {
            super.lerpTo(x, y, z, yRot, xRot, steps);
            return;
        }
        Vec3 incoming = new Vec3(x, y, z);
        if (!this.clientHasNetPose) {
            this.clientHasNetPose = true;
            this.clientNetPos = incoming;
            this.clientLastNetPos = incoming;
            this.clientNetYaw = yRot;
            this.clientNetPitch = xRot;
            this.setPos(x, y, z);
            this.setYRot(yRot);
            this.setXRot(xRot);
            this.yBodyRot = yRot;
            this.yHeadRot = yRot;
            this.setOldPosAndRot();
        } else {
            this.clientLastNetPos = this.clientNetPos;
            this.clientNetPos = incoming;
            this.clientNetYaw = yRot;
            this.clientNetPitch = xRot;
        }
        this.clientPacketReceived = true;
        this.clientTicksWithoutPacket = 0;
        // 禁用 LivingEntity 默认 lerpSteps=3 步进，防止与 1 tick 网络包频率耦合产生时快时慢的震荡。
        this.lerpSteps = 0;
    }

    @Override
    public double lerpTargetX() {
        return this.level().isClientSide && this.clientHasNetPose ? this.clientNetPos.x : super.lerpTargetX();
    }

    @Override
    public double lerpTargetY() {
        return this.level().isClientSide && this.clientHasNetPose ? this.clientNetPos.y : super.lerpTargetY();
    }

    @Override
    public double lerpTargetZ() {
        return this.level().isClientSide && this.clientHasNetPose ? this.clientNetPos.z : super.lerpTargetZ();
    }

    @Override
    public float lerpTargetYRot() {
        return this.level().isClientSide && this.clientHasNetPose ? this.clientNetYaw : super.lerpTargetYRot();
    }

    @Override
    public float lerpTargetXRot() {
        return this.level().isClientSide && this.clientHasNetPose ? this.clientNetPitch : super.lerpTargetXRot();
    }

    @Override
    public void move(MoverType type, Vec3 movement) {
    }

    @Override
    public void travel(Vec3 input) {
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    public boolean isNoGravity() {
        return true;
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean canChangeDimensions(Level oldLevel, Level newLevel) {
        return false;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        if (!chainInitialized || deathTime > 0) {
            return this.getBoundingBox().inflate(54.0D, 36.0D, 54.0D);
        }
        // 同时覆盖插值两端。头和体节保留 8 格旋转余量，前后鳍另计最长鳍刺的完整展幅。
        double x0 = Math.min(headPose.x, headPose.prevX) - 8, x1 = Math.max(headPose.x, headPose.prevX) + 8;
        double y0 = Math.min(headPose.y, headPose.prevY) - 8, y1 = Math.max(headPose.y, headPose.prevY) + 8;
        double z0 = Math.min(headPose.z, headPose.prevZ) - 8, z1 = Math.max(headPose.z, headPose.prevZ) + 8;
        for (int i = 0; i < segments.length; i++) {
            GlaucusKinematics.NodePose node = segments[i];
            double reach = i == GlaucusFinLayout.FORE.segment() ? GlaucusFinLayout.FORE.reach() + 2
                    : i == GlaucusFinLayout.HIND.segment() ? GlaucusFinLayout.HIND.reach() + 2 : 8;
            x0 = Math.min(x0, Math.min(node.x, node.prevX) - reach);
            y0 = Math.min(y0, Math.min(node.y, node.prevY) - reach);
            z0 = Math.min(z0, Math.min(node.z, node.prevZ) - reach);
            x1 = Math.max(x1, Math.max(node.x, node.prevX) + reach);
            y1 = Math.max(y1, Math.max(node.y, node.prevY) + reach);
            z1 = Math.max(z1, Math.max(node.z, node.prevZ) + reach);
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }

    @Override
    protected void registerGoals() {
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this, GlaucusBossEntity.class) {
            @Override
            public boolean canUse() {
                if (GlaucusBossEntity.this.isTargetingLocked()) {
                    return false;
                }
                LivingEntity current = this.mob.getTarget();
                LivingEntity attacker = this.mob.getLastHurtByMob();
                if (current instanceof Player && GlaucusBossEntity.this.isActiveTargetValid(current)
                        && !(attacker instanceof Player)) {
                    return false;
                }
                return super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                if (GlaucusBossEntity.this.isTargetingLocked()) {
                    return false;
                }
                LivingEntity current = this.mob.getTarget();
                if (current == null) {
                    current = this.targetMob;
                }
                return current != null && GlaucusBossEntity.this.isActiveTargetValid(current) && super.canContinueToUse();
            }
        });
        this.targetSelector.addGoal(2, new GlaucusNearestTargetGoal<>(this, Player.class, 0, null));
        this.targetSelector.addGoal(3, new GlaucusNearestTargetGoal<>(this, LivingEntity.class, 10,
                target -> target.attackable() && !(target instanceof GlaucusBossEntity)));
    }

    /** 入场阶段在抵达信标附近前锁定索敌，避免刚召唤便追逐远处目标飞离信标。 */
    public boolean isTargetingLocked() {
        return getPhase() == PHASE_ENTRANCE;
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (target != null && isTargetingLocked()) {
            return;
        }
        LivingEntity current = this.getTarget();
        if (target != null && !(target instanceof Player)
                && current instanceof Player && isActiveTargetValid(current)) {
            return;
        }
        super.setTarget(target);
    }

    @Override
    public boolean canAttackType(EntityType<?> type) {
        return type != EntityType.ARMOR_STAND && type != this.getType();
    }

    private boolean isActiveTargetValid(LivingEntity target) {
        double range = this.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (getPhase() == PHASE_ENTRANCE) {
            range = Math.max(range, 220.0D);
        }
        return this.activeTargetConditions
                .range(range)
                .test(this, target);
    }

    /**
     * 统一受击生物过滤（用于漩涡、蛇形火焰范围伤害与召唤/入场目标校验）：
     * 除蓝龙自身（及自身部位）外，对所有存活生物生效；排除旁观者、创造模式玩家与盔甲架。
     */
    public static boolean isValidCombatTarget(@Nullable Entity candidate, @Nullable Entity selfOwner) {
        if (!(candidate instanceof LivingEntity living) || !living.isAlive() || living.isSpectator()) {
            return false;
        }
        if (living instanceof ArmorStand) {
            return false;
        }
        if (selfOwner != null && (living == selfOwner || living.is(selfOwner))) {
            return false;
        }
        if (living instanceof Player p && (p.isCreative() || p.isSpectator())) {
            return false;
        }
        return true;
    }

    /**
     * 撞击判定受击生物过滤：
     * 在 {@link #isValidCombatTarget(Entity, Entity)} 基础上忽略构造体实体，不对其造成碰撞伤害。
     */
    public static boolean isValidContactTarget(@Nullable Entity candidate, @Nullable Entity selfOwner) {
        return !(candidate instanceof IConstructEntity) && isValidCombatTarget(candidate, selfOwner);
    }

    private final class GlaucusNearestTargetGoal<T extends LivingEntity> extends NearestAttackableTargetGoal<T> {
        GlaucusNearestTargetGoal(GlaucusBossEntity boss, Class<T> targetType, int randomInterval,
                                 @Nullable Predicate<LivingEntity> targetPredicate) {
            super(boss, targetType, randomInterval, false, false, targetPredicate);
        }

        @Override
        protected AABB getTargetSearchArea(double targetDistance) {
            return this.mob.getBoundingBox().inflate(targetDistance, targetDistance, targetDistance);
        }

        @Override
        public boolean canUse() {
            return !GlaucusBossEntity.this.isTargetingLocked() && super.canUse();
        }

        @Override
        protected void findTarget() {
            this.targetConditions.range(this.getFollowDistance());
            super.findTarget();
        }

        @Override
        public boolean canContinueToUse() {
            if (GlaucusBossEntity.this.isTargetingLocked()) {
                return false;
            }
            LivingEntity current = this.mob.getTarget();
            if (current == null) {
                current = this.targetMob;
            }
            return current != null && GlaucusBossEntity.this.isActiveTargetValid(current) && super.canContinueToUse();
        }
    }

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        this.bossEvent.setName(this.getDisplayName());
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        this.bossEvent.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossEvent.removePlayer(player);
    }

    public int getPhase() {
        return this.entityData.get(DATA_PHASE);
    }

    public int getPhaseTicks() {
        return this.entityData.get(DATA_PHASE_TICKS);
    }

    public GlaucusKinematics.NodePose getHeadPose() {
        return this.headPose;
    }

    public GlaucusKinematics.NodePose[] getSegments() {
        return this.segments;
    }

    public boolean isChainInitialized() {
        return this.chainInitialized;
    }

    /** 供客户端渲染器驱动头部与悬浮鳍盘的充能发光强度 */
    public float getChargeGlowRatio(float partialTick) {
        int phase = getPhase();
        float t = getVisualPhaseTicks(partialTick);
        if (phase == PHASE_MAELSTROM) {
            if (t <= GlaucusMaelstromEntity.CHARGE_TICKS) {
                return Mth.clamp(t / (float) GlaucusMaelstromEntity.CHARGE_TICKS, 0.0F, 1.0F);
            }
            return Mth.clamp(1.0F - (t - GlaucusMaelstromEntity.CHARGE_TICKS) / 18.0F, 0.0F, 1.0F);
        }
        if (phase == PHASE_VENOM) {
            if (t >= VENOM_INITIAL_APPROACH_TICKS) {
                float elapsed = t - VENOM_INITIAL_APPROACH_TICKS;
                int volley = (int) (elapsed / VENOM_CYCLE_TICKS);
                if (volley < VENOM_MAX_VOLLEYS) {
                    float sub = elapsed - volley * VENOM_CYCLE_TICKS;
                    if (sub < VENOM_FIRE_SUB_START) {
                        return Mth.clamp(sub / (float) VENOM_FIRE_SUB_START, 0.0F, 1.0F);
                    }
                    if (sub <= VENOM_FIRE_SUB_END + 2.0F) {
                        return 1.0F;
                    }
                    return Mth.clamp(1.0F - (sub - VENOM_FIRE_SUB_END - 2.0F) / 8.0F, 0.0F, 1.0F);
                }
            }
            return 0.15F;
        }
        if (phase == PHASE_CONGLOBULATE) {
            return Mth.clamp(0.35F + 0.65F * (t / (float) CONGLOBULATE_SPEED_RAMP_TICKS), 0.35F, 1.0F);
        }
        if (phase == PHASE_BARRAGE) {
            return 0.45F;
        }
        return 0.0F;
    }

    /** 供客户端渲染器驱动全部 28 节体节在 Barrage 阶段依次充能发亮的波浪光效 */
    public float getSegmentChargeGlow(int segIndex, float partialTick) {
        if (getPhase() != PHASE_BARRAGE) {
            return 0.0F;
        }
        float t = getVisualPhaseTicks(partialTick);
        int start = barrageChargeStartTick(segIndex);
        int fire = barrageFireTick(segIndex);
        if (t < start) {
            return 0.0F;
        }
        if (t <= fire) {
            return Mth.clamp((t - start) / (float) BARRAGE_SEG_CHARGE_TICKS, 0.0F, 1.0F);
        }
        // 发射瞬间高亮后平滑熄灭
        return Mth.clamp(1.0F - (t - fire) / 10.0F, 0.0F, 1.0F);
    }

    float getVenomMouthOrbIntensity(float partialTick) {
        if (getPhase() != PHASE_VENOM) {
            return 0.0F;
        }
        return GlaucusKinematics.computeVenomMouthOrbIntensity(getVisualPhaseTicks(partialTick));
    }

    private float getVisualPhaseTicks(float partialTick) {
        if (this.level().isClientSide && this.clientVisualPhase == getPhase()) {
            return Mth.lerp(partialTick, this.clientPrevPhaseTicks, this.clientPhaseTicks);
        }
        return getPhaseTicks() + partialTick;
    }

    float getHeadRenderScale(float partialTick) {
        return GlaucusKinematics.HEAD_SCALE * GlaucusKinematics.WORLD_SCALE
                * (1.0F + getChargeGlowRatio(partialTick) * 0.06F);
    }

    Vec3 getMouthRenderPos(float partialTick) {
        return GlaucusKinematics.mouthPosition(this.headPose.lerpPos(partialTick),
                this.headPose.lerpYaw(partialTick), this.headPose.lerpPitch(partialTick),
                this.headPose.lerpRoll(partialTick), getHeadRenderScale(partialTick));
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.homeAnchorSet) {
            this.homeAnchor = this.position().add(0.0D, 6.0D, 0.0D);
            this.homeAnchorSet = true;
        }
        // 服务端只有飞行控制器移动本体；两次 AI 步之间的外部移位不能作为部位速度。
        if (!this.chainInitialized || this.position().distanceToSqr(headPose.x, headPose.y, headPose.z)
                > (this.level().isClientSide ? 256.0D : 1.0E-8D)) {
            float initYaw = this.getYRot();
            this.bodyYawSmooth = initYaw;
            this.bodyPitchSmooth = 0.0F;
            this.currentRoll = 0.0F;
            this.headPose.snapTo(this.getX(), this.getY(), this.getZ(), initYaw, 0.0F, 0.0F);
            GlaucusKinematics.initChain(this.segments, this.getX(), this.getY(), this.getZ(), initYaw);
            this.trailHistory.resetLinear(this.getX(), this.getY(), this.getZ(), initYaw);
            resetContactMotion();
            this.chainInitialized = true;
        }

        if (!this.level().isClientSide) {
            applyConfiguredAttributes();
            serverTickCombat();
            this.bossEvent.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));
            this.bossEvent.setName(this.getDisplayName());
        } else {
            clientTickVisuals();
        }

        updateFinPostures();
        updateKinematicChain();
        updatePartHitboxes();
        if (!this.level().isClientSide && this.isAlive()) {
            applyContactDamage();
        }
    }

    /**
     * 启动从视野外高空俯冲进入战场的入场阶段：
     * 固定战场锚点、将体节链沿俯冲方向初始化，待高速盘旋切入战场后再正式开始四阶段循环。
     */
    public void startArenaEntrance(Vec3 arenaCenter, @Nullable LivingEntity initiator) {
        this.homeAnchor = arenaCenter.add(0.0D, 14.0D, 0.0D);
        this.homeAnchorSet = true;
        this.orbitDirection = this.random.nextBoolean() ? 1 : -1;
        this.entityData.set(DATA_PHASE, PHASE_ENTRANCE);
        this.phaseTicks = 0;
        this.entityData.set(DATA_PHASE_TICKS, 0);

        Vec3 toArena = this.homeAnchor.subtract(this.position());
        Vec3 entryDir = toArena.lengthSqr() > 1.0E-4D ? toArena.normalize() : new Vec3(0.0D, -0.2D, 1.0D).normalize();
        float initYaw = GlaucusKinematics.yawFromVector(entryDir);
        float initPitch = GlaucusKinematics.pitchFromVector(entryDir);
        this.bodyYawSmooth = initYaw;
        this.bodyPitchSmooth = initPitch;
        this.currentRoll = 0.0F;
        this.setYRot(initYaw);
        this.setXRot(initPitch);
        this.yBodyRot = initYaw;
        this.yHeadRot = initYaw;
        super.setDeltaMovement(entryDir.scale(ENTRANCE_SPEED * 0.85D));
        this.headPose.snapTo(this.getX(), this.getY(), this.getZ(), initYaw, initPitch, 0.0F);
        GlaucusKinematics.initChain(this.segments, this.getX(), this.getY(), this.getZ(), initYaw);
        this.trailHistory.resetLinear(this.getX(), this.getY(), this.getZ(), initYaw);
        resetContactMotion();
        this.chainInitialized = true;

        // 入场阶段先不索敌，记录触发者，抵达信标附近后再恢复索敌
        this.entranceInitiatorUuid = initiator != null && isValidCombatTarget(initiator, this)
                ? initiator.getUUID() : null;
        this.setTarget(null);
    }

    private void serverTickCombat() {
        if (!this.isAlive()) {
            releaseActiveChargingMaelstrom();
            super.setDeltaMovement(this.getDeltaMovement().scale(0.88D));
            return;
        }

        LivingEntity target = getCombatTarget();
        if (this.getTarget() != null && target == null) {
            this.setTarget(null);
        }
        if (getPhase() == PHASE_ENTRANCE) {
            this.phaseTicks++;
            this.entityData.set(DATA_PHASE_TICKS, this.phaseTicks);
            tickEntrancePhase(target);
            return;
        }
        Vec3 combatCenter = target != null ? target.position() : this.homeAnchor;
        // 无目标时围绕出生地持续执行四阶段循环。
        if (getPhase() == PHASE_IDLE) {
            this.playSound(ModSounds.GLAUCUS_ARRIVAL.get(), 0.95F, 1.0F);
            enterPhase(PHASE_MAELSTROM);
        }

        this.phaseTicks++;
        this.entityData.set(DATA_PHASE_TICKS, this.phaseTicks);

        switch (getPhase()) {
            case PHASE_MAELSTROM -> tickMaelstromPhase(combatCenter);
            case PHASE_BARRAGE -> tickBarragePhase(combatCenter, target);
            case PHASE_VENOM -> tickVenomPhase(target);
            case PHASE_CONGLOBULATE -> {
                if (!GlaucusKinematics.isValidAnchor(this.conglobulateAnchor)) {
                    this.conglobulateAnchor = computeConglobulateFallbackAnchor();
                }
                tickConglobulatePhase(this.conglobulateAnchor);
            }
            default -> enterPhase(PHASE_MAELSTROM);
        }

        // 阶段时长到期后严格按 0 -> 1 -> 2 -> 3 -> 0 推进
        if (this.phaseTicks >= phaseDurationTicks(getPhase())) {
            releaseActiveChargingMaelstrom();
            int next = nextCombatPhase(getPhase());
            if (this.random.nextFloat() < 0.40F) {
                this.orbitDirection = -this.orbitDirection;
            }
            enterPhase(next);
        }
    }

    @Nullable
    LivingEntity getCombatTarget() {
        if (isTargetingLocked()) {
            return null;
        }
        LivingEntity target = this.getTarget();
        return this.isAlive() && target != null && target.level() == this.level()
                && isActiveTargetValid(target) ? target : null;
    }

    private void enterPhase(int newPhase) {
        this.entityData.set(DATA_PHASE, newPhase);
        this.phaseTicks = 0;
        this.entityData.set(DATA_PHASE_TICKS, 0);

        if (newPhase == PHASE_VENOM) {
            this.venomFireLockVolley = -1;
            this.venomYawRateDeg = 0.0D;
            this.venomPitchRateDeg = 0.0D;
        } else if (newPhase == PHASE_CONGLOBULATE) {
            LivingEntity target = getCombatTarget();
            Vec3 targetPos = target != null ? target.position() : null;
            this.conglobulateAnchor = GlaucusKinematics.isValidAnchor(targetPos)
                    ? targetPos
                    : computeConglobulateFallbackAnchor();
        }
    }

    private void playFollowingSound(SoundEvent sound, float volume) {
        if (!isSilent()) {
            level().playSound(null, this, sound, SoundSource.HOSTILE, volume, 1.0F);
        }
    }

    private void playSoundAt(Vec3 pos, SoundEvent sound, float volume, float pitch) {
        if (!isSilent()) {
            level().playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    private Vec3 computeConglobulateFallbackAnchor() {
        return GlaucusKinematics.computeConglobulateFallbackAnchor(
                this.position(), getHeadForwardVec(), this.bodyYawSmooth);
    }

    /** 从高空弧线俯冲，入场和声在接近中心时渐强，抵达后转入常规四阶段战斗。 */
    private void tickEntrancePhase(@Nullable LivingEntity target) {
        Vec3 anchor = target != null ? target.position().lerp(this.homeAnchor, 0.45D) : this.homeAnchor;
        Vec3 toAnchor = anchor.subtract(this.position());
        double horizDist = Math.hypot(toAnchor.x, toAnchor.z);

        double desiredY = Math.max(sampleGroundY(this.getX(), this.getZ()) + 6.0D,
                this.homeAnchor.y + Mth.clamp((horizDist - ENTRANCE_ARRIVAL_RADIUS) * 0.22D, 0.0D, 18.0D));
        Vec3 swoopGoal = new Vec3(anchor.x, desiredY, anchor.z);
        if (horizDist > 12.0D) {
            // 叠加温和的侧翼切入偏置，形成更具气势的弧线俯冲而不是笔直下坠
            double lateral = Math.min(20.0D, horizDist * 0.24D) * this.orbitDirection;
            double invH = 1.0D / horizDist;
            swoopGoal = swoopGoal.add(-toAnchor.z * invH * lateral, 0.0D, toAnchor.x * invH * lateral);
        }

        double speedFactor = Mth.clamp((horizDist - 18.0D) / 52.0D, 0.0D, 1.0D);
        double speed = Mth.lerp(speedFactor, GlaucusKinematics.ENTRANCE_MIN_SPEED, ENTRANCE_SPEED);
        double cueRadiusSqr = ENTRANCE_SOUND_RADIUS * ENTRANCE_SOUND_RADIUS;
        boolean outside = this.distanceToSqr(this.homeAnchor) > cueRadiusSqr;
        steerToward(swoopGoal, speed, 6.0D, 5.5D, 0.16D);
        if ((outside || this.phaseTicks == 1) && this.distanceToSqr(this.homeAnchor) <= cueRadiusSqr) {
            playFollowingSound(ModSounds.GLAUCUS_ARRIVAL.get(), 0.95F);
        }

        if ((horizDist <= ENTRANCE_ARRIVAL_RADIUS && Math.abs(this.getY() - this.homeAnchor.y) <= 22.0D)
                || this.phaseTicks >= ENTRANCE_MAX_TICKS) {
            LivingEntity initiator = resolveEntranceInitiator();
            enterPhase(PHASE_MAELSTROM);
            this.entranceInitiatorUuid = null;
            // 抵达信标附近后解除索敌锁定，并优先锁定最初触发信标的玩家
            if (initiator != null && isValidCombatTarget(initiator, this)) {
                this.setTarget(initiator);
            }
        }
    }

    @Nullable
    private LivingEntity resolveEntranceInitiator() {
        if (this.entranceInitiatorUuid != null && this.level() instanceof ServerLevel serverLevel) {
            Player player = serverLevel.getPlayerByUUID(this.entranceInitiatorUuid);
            if (player != null) {
                return player;
            }
        }
        return null;
    }

    /** 无目标时的空中巡游：绕出生锚点三维 8 字滑翔 */
    private Vec3 getPatrolGoal() {
        double t = this.tickCount * 0.025D;
        double tx = this.homeAnchor.x + Math.cos(t) * 18.0D;
        double tz = this.homeAnchor.z + Math.sin(t * 2.0D) * 12.0D;
        double ground = sampleGroundY(tx, tz);
        double ty = Math.max(ground + 7.0D, this.homeAnchor.y + Math.sin(t * 1.3D) * 2.5D);
        return new Vec3(tx, ty, tz);
    }

    /**
     * Phase 0 — MAELSTROM（175 tick = 8.75s）：
     * 原版 {@code enemyGlaucusMaelstrom} + {@code enemyCirclePlayer}：
     * 慢速绕玩家盘游并在口前生成追踪漩涡，持续 120 tick（6.0s）线性蓄力膨胀后自动释放追踪。
     */
    private void tickMaelstromPhase(Vec3 center) {
        double swimMod = 1.0D + Math.sin(this.phaseTicks * 0.08D) * 0.14D;
        boolean charging = this.phaseTicks <= GlaucusMaelstromEntity.CHARGE_TICKS;
        // 蓄力涡流期间必须尝试返回地面附近高度，防止与空中目标持续滞留高空
        steerCircle(center, 18.5D, GlaucusKinematics.MAELSTROM_ORBIT_SPEED * swimMod, 4.5D, charging ? 6.0D : 3.5D, 4.5D, 3.5D, charging);

        if (this.phaseTicks == 1) {
            GlaucusMaelstromEntity orb = GlaucusMaelstromEntity.createCharging(this);
            if (this.level().addFreshEntity(orb)) {
                this.activeChargingMaelstromUuid = orb.getUUID();
                playFollowingSound(ModSounds.GLAUCUS_MAELSTROM_CHARGE.get(), 0.76F);
            }
        } else if (this.phaseTicks == GlaucusMaelstromEntity.CHARGE_TICKS + 1) {
            // 兜底确保 120 tick 蓄力完成后释放
            releaseActiveChargingMaelstrom();
        }
    }

    private void releaseActiveChargingMaelstrom() {
        if (this.activeChargingMaelstromUuid == null || !(this.level() instanceof ServerLevel sl)) {
            this.activeChargingMaelstromUuid = null;
            return;
        }
        Entity entity = sl.getEntity(this.activeChargingMaelstromUuid);
        if (entity instanceof GlaucusMaelstromEntity orb && orb.isAlive() && !orb.isReleased()) {
            orb.releaseFromOwner();
        }
        this.activeChargingMaelstromUuid = null;
    }

    /**
     * Phase 1 — BARRAGE（175 tick = 8.75s）：
     * 原版 {@code enemyGlaucusBarrage} + {@code enemyCirclePlayer}：
     * 较快速度侧翼绕飞，全部 28 节体节按 {@code 10 + round(i * 10/3)} 顺序起蓄（各蓄 50 tick），
     * 在第 {@code 60..150} tick 间依次从每节左右 {@code ±45°} 同时发射 2 枚先慢后快的半追踪飞镖（共 56 枚）。
     */
    private void tickBarragePhase(Vec3 center, @Nullable LivingEntity target) {
        double swimMod = 1.0D + Math.sin(this.phaseTicks * 0.10D) * 0.10D;
        steerCircle(center, 20.0D, GlaucusKinematics.BARRAGE_ORBIT_SPEED * swimMod, 9.0D, 5.0D, 5.2D, 3.8D);

        for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
            if (this.phaseTicks == barrageFireTick(i)) {
                fireSegmentDualBarrageDarts(i, target);
            }
        }
    }

    private void fireSegmentDualBarrageDarts(int segIdx, @Nullable LivingEntity target) {
        GlaucusKinematics.NodePose seg = this.segments[segIdx];
        Vec3 segPos = seg.pos();
        double segYawRad = seg.yaw * Mth.DEG_TO_RAD;
        double segPitchRad = seg.pitch * Mth.DEG_TO_RAD;

        // 计算朝向玩家的温和垂向倾角，确保三维空间中飞镖能平滑进入玩家高度层
        double verticalBias = -Math.sin(segPitchRad * 0.35D);
        if (target != null) {
            Vec3 toTarget = MultipartHitScan.closestHitboxCenter(target, segPos).subtract(segPos);
            verticalBias = Mth.clamp(toTarget.y / Math.max(1.0D, toTarget.horizontalDistance()), -0.32D, 0.36D);
        }

        // 原版 shotCount=2, shotAngleStart=-45, shotAngleIncrement=90 -> 相对体节朝向 -45° 与 +45° 各一发
        double cosP = Math.cos(segPitchRad * 0.35D);
        float rel = GlaucusKinematics.segmentRelScale(segIdx);
        double spawnOffset = Math.max(0.55D, 1.05D * GlaucusKinematics.WORLD_SCALE * rel);
        for (int side = -1; side <= 1; side += 2) {
            double shotYawRad = segYawRad + side * BARRAGE_ANGLE_OFFSET_DEG * Mth.DEG_TO_RAD;
            Vec3 dir = new Vec3(
                    -Math.sin(shotYawRad) * cosP,
                    verticalBias + 0.08D,
                    Math.cos(shotYawRad) * cosP
            ).normalize();

            Vec3 spawnPos = segPos.add(dir.scale(spawnOffset));

            GlaucusProjectileEntity dart = GlaucusProjectileEntity.createBarrageDart(this.level(), this, spawnPos, dir);
            this.level().addFreshEntity(dart);
        }
    }

    /**
     * Phase 2 — VENOM（175 tick = 8.75s）：
     * 原版 {@code enemyGlaucusVenom} + {@code enemyHuntPlayer}：
     * 直接朝玩家游弋瞄准 -> 显著减速蓄力 -> 喷射 27 枚蛇形随机大小高频静默火焰弹 -> 提速恢复移动。
     */
    private void tickVenomPhase(@Nullable LivingEntity target) {
        double targetSpeed = computeVenomTargetSpeed(this.phaseTicks);
        boolean inSlowAimWindow = targetSpeed < VENOM_CRUISE_SPEED * 0.65D;
        boolean firing = GlaucusKinematics.isVenomFiringAt(this.phaseTicks);

        // 直接对准玩家（高度略高于玩家 2.6 格，使蛇形火焰沿近水平平面穿行并清晰可读）
        Vec3 huntGoal;
        if (target == null) {
            huntGoal = getPatrolGoal();
        } else {
            double goalY = GlaucusKinematics.desiredCombatAltitude(
                    target.getY(), sampleGroundY(this.getX(), this.getZ()),
                    sampleGroundY(target.getX(), target.getZ()), 2.6D, 2.5D);
            huntGoal = new Vec3(target.getX(), goalY, target.getZ());
        }

        Vec3 steerDir = target != null
                ? GlaucusKinematics.computeVenomSteerDirection(
                        this.position(), getHeadForwardVec(), this.segments[0].pos(), huntGoal, this.orbitDirection)
                : huntGoal.subtract(this.position());

        double maxYawTurn;
        double maxPitchTurn;
        if (firing) {
            int elapsed = this.phaseTicks - VENOM_INITIAL_APPROACH_TICKS;
            int volleyIndex = elapsed / VENOM_CYCLE_TICKS;
            if (volleyIndex != this.venomFireLockVolley) {
                this.venomFireLockVolley = volleyIndex;
                this.venomFireAnchorYaw = this.bodyYawSmooth;
                this.venomFireAnchorPitch = this.bodyPitchSmooth;
            }
            steerDir = GlaucusKinematics.clampVenomFiringDirection(
                    steerDir, this.venomFireAnchorYaw, this.venomFireAnchorPitch);
            maxYawTurn = GlaucusKinematics.VENOM_FIRE_MAX_YAW_TURN_DEG;
            maxPitchTurn = GlaucusKinematics.VENOM_FIRE_MAX_PITCH_TURN_DEG;
        } else {
            maxYawTurn = (inSlowAimWindow ? 3.8D : 5.5D) * GlaucusKinematics.VENOM_TURN_LIMIT_RELAXATION;
            maxPitchTurn = (inSlowAimWindow ? 2.8D : 4.2D) * GlaucusKinematics.VENOM_TURN_LIMIT_RELAXATION;
            if (GlaucusKinematics.isVenomPreparingAt(this.phaseTicks)) {
                maxYawTurn *= VENOM_AIM_TURN_MULTIPLIER;
                maxPitchTurn *= VENOM_AIM_TURN_MULTIPLIER;
            }
        }

        GlaucusKinematics.VenomSteerResult steerResult = GlaucusKinematics.steerVenomVelocity3D(
                this.getDeltaMovement(), steerDir, targetSpeed, maxYawTurn, maxPitchTurn, 0.24D,
                this.venomYawRateDeg, this.venomPitchRateDeg);
        this.venomYawRateDeg = steerResult.yawRateDeg();
        this.venomPitchRateDeg = steerResult.pitchRateDeg();
        applyVelocityAndMove(steerResult.velocity());

        if (firing) {
            int inVolley = (this.phaseTicks - VENOM_INITIAL_APPROACH_TICKS) % VENOM_CYCLE_TICKS;
            fireVenomSerpentineSalvo(inVolley == VENOM_FIRE_SUB_START);
        }
    }

    private void fireVenomSerpentineSalvo(boolean playSound) {
        Vec3 mouth = getMouthWorldPos();
        // 严格沿蓝龙头部当前朝向发射，不再直接锁定目标位置
        Vec3 aimAxis = getHeadForwardVec().normalize();

        Vec3 worldUp = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 right = aimAxis.cross(worldUp);
        if (right.lengthSqr() < 1.0E-4D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(aimAxis).normalize();

        // 每 tick 喷射 9 枚，连续 3 tick 共 27 枚（对应原版 shotCount=30, ±30° 散布, 速度大跨度随机）
        int salvoCount = 9;
        for (int i = 0; i < salvoCount; i++) {
            double yawSpreadRad = (this.random.nextDouble() - 0.5D) * Math.toRadians(60.0D); // ±30°
            double pitchSpreadRad = (this.random.nextDouble() - 0.5D) * Math.toRadians(18.0D);
            Vec3 dir = GlaucusKinematics.rotateAroundAxis(aimAxis, up, yawSpreadRad);
            dir = GlaucusKinematics.rotateAroundAxis(dir, right, pitchSpreadRad).normalize();
            // 原版 shotVelocity=10, shotVelocityRandomRange=10 -> 宽跨度初速 [0.42, 1.04] 格/tick
            double speed = Mth.lerp(this.random.nextDouble(), 0.42D, 1.04D);
            GlaucusVenomSpitEntity spit = GlaucusVenomSpitEntity.create(
                    this.level(), this, mouth, dir.scale(speed), 0.55F);
            this.level().addFreshEntity(spit);
        }

        if (playSound) {
            playSoundAt(mouth, ModSounds.GLAUCUS_VENOM_SPIT.get(), 0.85F, 1.0F);
        }
    }

    /**
     * Phase 3 — CONGLOBULATE（250 tick = 12.5s）：
     * 以目标（优先玩家）为螺旋中心进行原版 {@code enemySwirl} 向心盘旋，同时速度线性拉升（0.60 -> 1.24）
     * 且转向角速度线性衰减（10.8° -> 2.25°/tick），形成先贴近玩家紧密盘绕、随后自然甩开为
     * 横扫全场高速大螺旋的标志性轨迹。
     */
    private void tickConglobulatePhase(Vec3 swirlOrigin) {
        if (!GlaucusKinematics.isValidAnchor(swirlOrigin)) {
            swirlOrigin = computeConglobulateFallbackAnchor();
            this.conglobulateAnchor = swirlOrigin;
        }
        double[] kin = computeConglobulateKinematics(this.phaseTicks);
        double targetSpeed = kin[0];
        double maxYawTurnDeg = kin[1];

        double centerGround = sampleGroundY(swirlOrigin.x, swirlOrigin.z);
        double bossGround = sampleGroundY(this.getX(), this.getZ());
        double desiredY = GlaucusKinematics.desiredCombatAltitude(
                swirlOrigin.y,
                bossGround,
                centerGround,
                2.4D + Math.sin(this.phaseTicks * 0.07D) * 0.98D,
                2.8D
        );
        double groundReturnY = GlaucusKinematics.desiredGroundReturnAltitude(bossGround, centerGround, 2.8D)
                + Math.sin(this.phaseTicks * 0.07D) * 0.70D;
        // 盘旋期间若锚点位于高空，逐步将盘旋高度拉回地面附近
        double descentT = Mth.clamp(this.phaseTicks / 90.0D, 0.0D, 1.0D);
        double swirlY = desiredY > groundReturnY ? Mth.lerp(descentT, desiredY, groundReturnY) : desiredY;
        Vec3 centerAtHeight = new Vec3(swirlOrigin.x, swirlY, swirlOrigin.z);

        // 指向目标中心；接近中心时叠加切向偏置，确保平滑绕目标成螺旋而不直线穿心来回折返
        Vec3 toCenter = centerAtHeight.subtract(this.position());
        double horizDist = Math.sqrt(toCenter.x * toCenter.x + toCenter.z * toCenter.z);
        Vec3 steerDir;
        if (horizDist > 0.25D) {
            Vec3 radialHoriz = new Vec3(toCenter.x / horizDist, 0.0D, toCenter.z / horizDist);
            Vec3 tangent = new Vec3(-radialHoriz.z * this.orbitDirection, 0.0D, radialHoriz.x * this.orbitDirection);
            double tangentWeight = horizDist < 10.0D ? Mth.lerp(horizDist / 10.0D, 0.85D, 0.28D) : 0.14D;
            double vertComp = Mth.clamp(toCenter.y * 0.14D, -0.45D, 0.45D);
            steerDir = radialHoriz.add(tangent.scale(tangentWeight)).add(0.0D, vertComp, 0.0D).normalize();
        } else {
            double ang = this.bodyYawSmooth * Mth.DEG_TO_RAD + this.orbitDirection * 0.5D;
            steerDir = new Vec3(-Math.sin(ang), 0.0D, Math.cos(ang));
        }

        Vec3 nextVel = GlaucusKinematics.steerVelocity3D(
                this.getDeltaMovement(), steerDir, targetSpeed, maxYawTurnDeg, 5.5D, 0.22D);
        applyVelocityAndMove(nextVel);
    }

    /** 通用原版 {@code enemyCirclePlayer} 侧翼绕飞逻辑 */
    private void steerCircle(Vec3 center, double orbitRadius, double speed,
                             double maxYawTurnDeg, double maxPitchTurnDeg,
                             double hoverAboveTarget, double minClearance) {
        steerCircle(center, orbitRadius, speed, maxYawTurnDeg, maxPitchTurnDeg, hoverAboveTarget, minClearance, false);
    }

    private void steerCircle(Vec3 center, double orbitRadius, double speed,
                             double maxYawTurnDeg, double maxPitchTurnDeg,
                             double hoverAboveTarget, double minClearance,
                             boolean returnToGround) {
        double angle = Math.atan2(this.getZ() - center.z, this.getX() - center.x)
                + this.orbitDirection * 0.36D;
        double goalX = center.x + Math.cos(angle) * orbitRadius;
        double goalZ = center.z + Math.sin(angle) * orbitRadius;
        double bossGround = sampleGroundY(this.getX(), this.getZ());
        double goalGround = sampleGroundY(goalX, goalZ);
        double goalY = returnToGround
                ? GlaucusKinematics.desiredGroundReturnAltitude(bossGround, goalGround, minClearance)
                        + Math.sin(this.tickCount * 0.09D) * 0.56D
                : GlaucusKinematics.desiredCombatAltitude(
                        center.y,
                        bossGround,
                        goalGround,
                        hoverAboveTarget + Math.sin(this.tickCount * 0.09D) * 0.98D,
                        minClearance
                );
        steerToward(new Vec3(goalX, goalY, goalZ), speed, maxYawTurnDeg, maxPitchTurnDeg, 0.16D);
    }

    private void steerToward(Vec3 goalPos, double speed, double maxYawTurnDeg, double maxPitchTurnDeg, double accelLerp) {
        Vec3 desiredDir = goalPos.subtract(this.position());
        Vec3 nextVel = GlaucusKinematics.steerVelocity3D(
                this.getDeltaMovement(), desiredDir, speed, maxYawTurnDeg, maxPitchTurnDeg, accelLerp);
        applyVelocityAndMove(nextVel);
    }

    private void applyVelocityAndMove(Vec3 vel) {
        super.setDeltaMovement(vel);
        super.move(MoverType.SELF, vel);

        if (vel.lengthSqr() > 1.0E-5D) {
            float targetYaw = GlaucusKinematics.yawFromVector(vel);
            float targetPitch = GlaucusKinematics.pitchFromVector(vel);
            float yawDelta = Mth.wrapDegrees(targetYaw - this.bodyYawSmooth);
            this.bodyYawSmooth = targetYaw;
            this.bodyPitchSmooth = Mth.lerp(0.35F, this.bodyPitchSmooth, targetPitch);

            float rollBoost = getPhase() == PHASE_CONGLOBULATE ? 2.5F : 1.85F;
            float targetRoll = Mth.clamp(yawDelta * rollBoost, -GlaucusKinematics.MAX_ROLL_DEG, GlaucusKinematics.MAX_ROLL_DEG);
            this.currentRoll = Mth.lerp(0.28F, this.currentRoll, targetRoll);

            this.setYRot(this.bodyYawSmooth);
            this.setXRot(this.bodyPitchSmooth);
            this.yBodyRot = this.bodyYawSmooth;
            this.yHeadRot = this.bodyYawSmooth;
        }
    }

    private void resetContactMotion() {
        foreMotion.reset();
        hindMotion.reset();
        playerMotions.clear();
    }

    private void samplePlayerMotion(AABB bounds) {
        // 在首次碰撞前就开始采样，且不受接触冷却和受击筛选影响。
        AABB nearby = bounds.inflate(12.0D);
        for (Player player : this.level().players()) {
            if (player instanceof ServerPlayer serverPlayer && nearby.intersects(player.getBoundingBox())) {
                playerMotions.computeIfAbsent(player.getUUID(), id -> new GlaucusKinematics.PlayerMotion())
                        .sample(this.tickCount, player.position(), serverPlayer.getKnownMovement(), player.isFallFlying());
            }
        }
        playerMotions.values().removeIf(motion -> !motion.sampledAt(this.tickCount));
    }

    private void applyContactDamage() {
        if (this.tickCount % 40 == 0 && !this.contactCooldowns.isEmpty()) {
            this.contactCooldowns.entrySet().removeIf(e -> this.tickCount - e.getValue() > 40);
        }

        double speed = this.getDeltaMovement().length();
        int cooldown = GlaucusKinematics.computeCollisionCooldownTicks(speed);
        double bodyContactScale = GlaucusKinematics.CONTACT_HITBOX_SCALE;
        double finContactScale = GlaucusKinematics.FIN_CONTACT_RANGE_SCALE;
        double inflate = (speed > 0.85D ? 0.45D : 0.25D) * finContactScale;
        GlaucusKinematics.NodePose foreHost = this.segments[GlaucusFinLayout.FORE.segment()];
        GlaucusKinematics.NodePose hindHost = this.segments[GlaucusFinLayout.HIND.segment()];
        AABB foreBounds = GlaucusFinLayout.FORE.contactBounds(foreHost);
        AABB hindBounds = GlaucusFinLayout.HIND.contactBounds(hindHost);
        double x0 = Math.min(foreBounds.minX, hindBounds.minX), x1 = Math.max(foreBounds.maxX, hindBounds.maxX);
        double y0 = Math.min(foreBounds.minY, hindBounds.minY), y1 = Math.max(foreBounds.maxY, hindBounds.maxY);
        double z0 = Math.min(foreBounds.minZ, hindBounds.minZ), z1 = Math.max(foreBounds.maxZ, hindBounds.maxZ);
        for (GlaucusPartEntity part : this.allParts) {
            AABB box = part.getBoundingBox();
            x0 = Math.min(x0, box.minX);
            y0 = Math.min(y0, box.minY);
            z0 = Math.min(z0, box.minZ);
            x1 = Math.max(x1, box.maxX);
            y1 = Math.max(y1, box.maxY);
            z1 = Math.max(z1, box.maxZ);
        }
        AABB bounds = new AABB(x0, y0, z0, x1, y1, z1);

        samplePlayerMotion(bounds);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(LivingEntity.class, bounds.inflate(inflate),
                victim -> isValidContactTarget(victim, this)
                        && this.tickCount - this.contactCooldowns.getOrDefault(victim.getUUID(), -cooldown) >= cooldown);
        if (candidates.isEmpty()) {
            return;
        }

        DamageSource source = this.damageSources().mobAttack(this);
        for (LivingEntity victim : candidates) {
            if (!victim.isAlive()) {
                continue;
            }
            AABB victimBox = victim.getBoundingBox();
            // 鳍与身体重叠时仍优先判鳍，前后鳍各自保留原有击退系数。
            if (foreBounds.intersects(victimBox)) {
                GlaucusFinLayout.FinHit hit = foreMotion.findHit(victimBox, finContactScale, foreHost.velocity());
                if (hit != null) {
                    hurtByContact(victim, source, hit.center(), hit.velocity(), GlaucusKinematics.FIN_COLLISION_DAMAGE, 0.9D);
                    continue;
                }
            }
            if (hindBounds.intersects(victimBox)) {
                GlaucusFinLayout.FinHit hit = hindMotion.findHit(victimBox, finContactScale, hindHost.velocity());
                if (hit != null) {
                    hurtByContact(victim, source, hit.center(), hit.velocity(), GlaucusKinematics.FIN_COLLISION_DAMAGE, 0.85D);
                    continue;
                }
            }
            AABB padded = victimBox.inflate(inflate);
            for (GlaucusPartEntity part : this.bodyParts) {
                AABB box = part.getBoundingBox();
                if (bodyContactScale <= 1.0D && !padded.intersects(box)) continue;
                if (padded.intersects(GlaucusKinematics.scaleAabbAroundCenter(box, bodyContactScale))) {
                    GlaucusKinematics.NodePose pose = part == headPart ? headPose : segments[part.segmentIndex];
                    hurtByContact(victim, source, part.position(), pose.velocity(), GlaucusKinematics.BODY_COLLISION_DAMAGE, 1.0D);
                    break;
                }
            }
        }
    }

    private Vec3 resolveTargetVelocity(LivingEntity target) {
        if (target instanceof ServerPlayer player) {
            GlaucusKinematics.PlayerMotion motion = playerMotions.get(player.getUUID());
            return motion != null ? motion.velocity() : Vec3.ZERO;
        }
        Vec3 deltaVel = target.getDeltaMovement();
        Vec3 stepVel = target.position().subtract(target.xo, target.yo, target.zo);
        return GlaucusKinematics.validStep(stepVel) && stepVel.lengthSqr() > deltaVel.lengthSqr() ? stepVel : deltaVel;
    }

    private void hurtByContact(LivingEntity victim, DamageSource source, Vec3 center, Vec3 partVelocity,
                               float baseDamage, double knockbackScale) {
        Vec3 targetVelocity = resolveTargetVelocity(victim);
        GlaucusKinematics.ContactImpact impact = GlaucusKinematics.contactImpact(
                partVelocity, targetVelocity, baseDamage);
        Vec3 relative = impact.relativeVelocity();
        Vec3 impactDir = relative.lengthSqr() > 1.0E-8D ? relative.normalize()
                : (partVelocity.lengthSqr() > 1.0E-8D ? partVelocity.normalize() : getHeadForwardVec());
        Vec3 forwardPush = impactDir.scale(0.35D);
        double knockback = impact.knockback() * knockbackScale;
        float damage = impact.damage() * this.getDamageOutputMultiplier();
        this.contactCooldowns.put(victim.getUUID(), this.tickCount);
        if (damage <= 0.0F) {
            return;
        }
        // 撞击使用普通受击反馈，独立于原版无敌刻与模组护盾无敌标记。
        victim.invulnerableTime = 0;
        InvincibilityMarkerManager.removeMarker(victim);
        boolean hurt = victim.hurt(source, damage);
        victim.invulnerableTime = 0;
        InvincibilityMarkerManager.removeMarker(victim);
        if (hurt) {
            Vec3 outward = victim.position().subtract(center);
            Vec3 push = (outward.lengthSqr() > 1.0E-4D ? outward.normalize() : new Vec3(0.0D, 0.2D, 1.0D))
                    .scale(0.65D).add(forwardPush).normalize();
            if (push.horizontalDistanceSqr() < 1.0E-4D) {
                push = getHeadForwardVec();
            }
            victim.knockback(knockback * CONTACT_KNOCKBACK_MULTIPLIER, -push.x, -push.z);
            playSoundAt(center, ModSounds.GLAUCUS_IMPACT.get(), 0.64F, 1.0F);
        }
    }

    private void clientTickVisuals() {
        int phase = getPhase();
        int phaseTicks = getPhaseTicks();
        this.clientPrevPhaseTicks = this.clientVisualPhase == phase ? this.clientPhaseTicks : phaseTicks;
        this.clientVisualPhase = phase;
        this.clientPhaseTicks = phaseTicks;

        stepClientFlight();

        float yaw = this.getYRot();
        float yawDelta = Mth.wrapDegrees(yaw - this.bodyYawSmooth);
        this.bodyYawSmooth = yaw;
        this.bodyPitchSmooth = this.getXRot();
        float rollBoost = phase == PHASE_CONGLOBULATE ? 2.5F : 1.85F;
        float targetRoll = Mth.clamp(yawDelta * rollBoost, -GlaucusKinematics.MAX_ROLL_DEG, GlaucusKinematics.MAX_ROLL_DEG);
        this.currentRoll = Mth.lerp(0.28F, this.currentRoll, targetRoll);
    }

    private void stepClientFlight() {
        if (!this.clientHasNetPose) {
            return;
        }
        boolean received = this.clientPacketReceived;
        this.clientPacketReceived = false;
        if (!received) {
            this.clientTicksWithoutPacket++;
        }

        if (this.deathTime > 0 || !this.isAlive()) {
            this.clientSyncedVelocity = Vec3.ZERO;
            Vec3 settled = this.position().lerp(this.clientNetPos, 0.35D);
            this.setPos(settled.x, settled.y, settled.z);
            return;
        }

        Vec3 vel;
        if (this.clientHasSyncedVelocity) {
            vel = this.clientSyncedVelocity;
        } else if (received && this.clientLastNetPos != null) {
            vel = this.clientNetPos.subtract(this.clientLastNetPos);
            if (vel.lengthSqr() > 4.0D) {
                vel = Vec3.ZERO;
            }
        } else {
            vel = Vec3.ZERO;
        }

        Vec3 currentPos = this.position();
        Vec3 nextPos = GlaucusKinematics.stepClientFlightPosition(
                currentPos, vel, this.clientNetPos, received, this.clientTicksWithoutPacket);
        if (nextPos == this.clientNetPos && currentPos.distanceToSqr(this.clientNetPos) > GlaucusKinematics.CLIENT_FLIGHT_TELEPORT_DIST_SQR) {
            this.setPos(nextPos.x, nextPos.y, nextPos.z);
            this.setOldPosAndRot();
        } else {
            this.setPos(nextPos.x, nextPos.y, nextPos.z);
        }

        float rotAlpha = received ? 0.55F : 0.35F;
        float nextYaw = Mth.rotLerp(rotAlpha, this.getYRot(), this.clientNetYaw);
        float nextPitch = Mth.lerp(rotAlpha, this.getXRot(), this.clientNetPitch);
        this.setYRot(nextYaw);
        this.setXRot(nextPitch);
        this.yBodyRot = nextYaw;
        this.yHeadRot = nextYaw;
    }

    private void updateKinematicChain() {
        // 死亡逐节碎裂期间冻结体节链在空中，使碎裂波从头向尾稳定推进而不错位抖动
        if (this.deathTime > 0 || !this.isAlive()) {
            this.headPose.recordPrev();
            for (GlaucusKinematics.NodePose seg : this.segments) {
                seg.recordPrev();
            }
            return;
        }
        this.headPose.recordPrev();
        this.headPose.x = this.getX();
        this.headPose.y = this.getY();
        this.headPose.z = this.getZ();
        this.headPose.yaw = this.bodyYawSmooth;
        this.headPose.pitch = this.bodyPitchSmooth;
        this.headPose.roll = this.currentRoll;

        int phase = getPhase();
        float waveAmp = (phase == PHASE_CONGLOBULATE) ? 0.55F
                : (phase == PHASE_VENOM ? 0.75F : 1.0F);
        GlaucusKinematics.stepChainAlongTrail(
                this.trailHistory,
                this.segments,
                this.headPose.x, this.headPose.y, this.headPose.z,
                this.headPose.yaw, this.headPose.pitch, this.headPose.roll,
                this.tickCount, waveAmp
        );
    }

    private void updateFinPostures() {
        this.prevForeFinSweepDelta = this.foreFinSweepDelta;
        this.prevForeFinSpread = this.foreFinSpread;
        this.prevHindFinSweepDelta = this.hindFinSweepDelta;
        this.prevHindFinSpread = this.hindFinSpread;
        if (this.deathTime > 0 || !this.isAlive()) {
            if (this.level().isClientSide) {
                this.prevFinDiscSpin = this.finDiscSpin;
                // 死亡后悬浮鳍盘逐渐失速停转
                float slow = Mth.clamp(1.0F - this.deathTime / 60.0F, 0.0F, 1.0F);
                this.finDiscSpin += 1.6F * slow;
            }
            return;
        }

        int phase = getPhase();
        float ticks = this.level().isClientSide ? this.clientPhaseTicks : this.phaseTicks;
        GlaucusKinematics.FinPosture foreTarget = GlaucusKinematics.computeTargetFinPosture(phase, ticks, false);
        GlaucusKinematics.FinPosture hindTarget = GlaucusKinematics.computeTargetFinPosture(phase, ticks, true);

        float damp = 0.14F;
        this.foreFinSweepDelta = Mth.lerp(damp, this.foreFinSweepDelta, foreTarget.sweepDeltaDeg());
        this.foreFinSpread = Mth.lerp(damp, this.foreFinSpread, foreTarget.fingerSpread());
        this.hindFinSweepDelta = Mth.lerp(damp, this.hindFinSweepDelta, hindTarget.sweepDeltaDeg());
        this.hindFinSpread = Mth.lerp(damp, this.hindFinSpread, hindTarget.fingerSpread());

        if (this.level().isClientSide) {
            this.prevFinDiscSpin = this.finDiscSpin;
            this.finDiscSpin += 2.2F + getChargeGlowRatio(1.0F) * 4.8F;
        }
    }

    GlaucusKinematics.FinPosture getFinPosture(boolean hindFin, float partialTick) {
        if (hindFin) {
            return new GlaucusKinematics.FinPosture(
                    Mth.lerp(partialTick, this.prevHindFinSweepDelta, this.hindFinSweepDelta),
                    Mth.lerp(partialTick, this.prevHindFinSpread, this.hindFinSpread));
        }
        return new GlaucusKinematics.FinPosture(
                Mth.lerp(partialTick, this.prevForeFinSweepDelta, this.foreFinSweepDelta),
                Mth.lerp(partialTick, this.prevForeFinSpread, this.foreFinSpread));
    }

    float getFinDiscSpin(float partialTick) {
        return Mth.lerp(partialTick, this.prevFinDiscSpin, this.finDiscSpin);
    }

    private void updatePartHitboxes() {
        syncPartPose(this.headPart, this.headPose.x, this.headPose.y - this.headPart.getBbHeight() * 0.5D, this.headPose.z);
        for (int idx = 0; idx < HITBOX_SEGMENT_INDICES.length; idx++) {
            GlaucusPartEntity part = this.segmentParts[idx];
            GlaucusKinematics.NodePose seg = this.segments[HITBOX_SEGMENT_INDICES[idx]];
            syncPartPose(part, seg.x, seg.y - part.getBbHeight() * 0.5D, seg.z);
        }
        List<GlaucusFinLayout.FinContact> fore = GlaucusFinLayout.FORE.contactsAt(
                this.segments[GlaucusFinLayout.FORE.segment()], getFinPosture(false, 1.0F));
        List<GlaucusFinLayout.FinContact> hind = GlaucusFinLayout.HIND.contactsAt(
                this.segments[GlaucusFinLayout.HIND.segment()], getFinPosture(true, 1.0F));
        syncFinHitboxes(this.foreFinParts, fore);
        syncFinHitboxes(this.hindFinParts, hind);
        if (!this.level().isClientSide) {
            foreMotion.update(fore);
            hindMotion.update(hind);
        }
    }

    private static void syncFinHitboxes(FinHitboxPair pair, List<GlaucusFinLayout.FinContact> contacts) {
        int sides = Math.min(2, contacts.size());
        for (int s = 0; s < sides; s++) {
            GlaucusFinLayout.FinContact contact = contacts.get(s);
            GlaucusPartEntity palm = pair.palms()[s];
            Vec3 center = contact.center();
            syncPartPose(palm, center.x, center.y - palm.getBbHeight() * 0.5D, center.z);

            List<GlaucusFinLayout.FingerContact> fingers = contact.fingers();
            for (FinBladeSample sample : pair.bladeSamplesBySide().get(s)) {
                GlaucusFinLayout.FingerContact fa = fingers.get(sample.fingerA());
                GlaucusFinLayout.FingerContact fb = fingers.get(sample.fingerB());
                Vec3 pos = fa.base().lerp(fa.tip(), sample.lerpT())
                        .add(fb.base().lerp(fb.tip(), sample.lerpT()))
                        .scale(0.5D);
                GlaucusPartEntity part = sample.part();
                syncPartPose(part, pos.x, pos.y - part.getBbHeight() * 0.5D, pos.z);
            }
        }
    }

    private static void syncPartPose(GlaucusPartEntity part, double x, double y, double z) {
        part.xo = part.getX();
        part.yo = part.getY();
        part.zo = part.getZ();
        part.xOld = part.getX();
        part.yOld = part.getY();
        part.zOld = part.getZ();
        part.setPos(x, y, z);
    }

    public Vec3 getHeadForwardVec() {
        double yawRad = this.bodyYawSmooth * Mth.DEG_TO_RAD;
        double pitchRad = this.bodyPitchSmooth * Mth.DEG_TO_RAD;
        double cosP = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosP, -Math.sin(pitchRad), Math.cos(yawRad) * cosP);
    }

    public Vec3 getMouthWorldPos() {
        return GlaucusKinematics.mouthPosition(this.position(), this.bodyYawSmooth, this.bodyPitchSmooth,
                this.currentRoll, getHeadRenderScale(0.0F));
    }

    private double sampleGroundY(double x, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (!this.level().hasChunkAt(this.blockPosition())) {
            return this.getY() - 6.0D;
        }
        int surface = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        if (surface <= this.level().getMinBuildHeight() + 1) {
            return Math.max(this.level().getMinBuildHeight() + 8, this.homeAnchor.y - 6.0D);
        }
        return surface;
    }

    public boolean hurtFromPart(GlaucusPartEntity part, DamageSource source, float amount) {
        if (this.isInvulnerableTo(source) || !this.isAlive()) {
            return false;
        }
        DamageSourceKey sourceKey = damageSourceKey(source);
        GlaucusKinematics.AreaDamageGuard.Decision decision = this.areaDamageGuard.evaluateHit(
                this.tickCount, sourceKey, part.getId(), isAreaDamageSource(source));
        if (decision.blocked()) {
            return false;
        }
        float scaled = amount * GlaucusKinematics.damageMultiplierForPart(
                part.partKind, part.segmentIndex, decision.areaDamage());
        boolean result = super.hurt(source, scaled);
        this.areaDamageGuard.recordHurtApplied(this.tickCount, sourceKey, result);
        if (result && (part.partKind == GlaucusKinematics.PartKind.HEAD
                || part.partKind == GlaucusKinematics.PartKind.FIN_PALM)
                && this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, part.getX(), part.getY() + part.getBbHeight() * 0.5D, part.getZ(),
                    8, 0.35, 0.35, 0.35, 0.08);
        }
        return result;
    }

    private record DamageSourceKey(Object typeKey, int directEntityId, int causingEntityId) {
    }

    private static DamageSourceKey damageSourceKey(DamageSource source) {
        Object typeKey = source.typeHolder().unwrapKey()
                .<Object>map(key -> key)
                .orElseGet(() -> source.getMsgId() != null ? source.getMsgId() : "");
        int directId = source.getDirectEntity() != null ? source.getDirectEntity().getId() : Integer.MIN_VALUE;
        int causingId = source.getEntity() != null ? source.getEntity().getId() : Integer.MIN_VALUE;
        return new DamageSourceKey(typeKey, directId, causingId);
    }

    private static boolean isExplosionDamageSource(DamageSource source) {
        if (source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypes.EXPLOSION)
                || source.is(DamageTypes.PLAYER_EXPLOSION)
                || source.is(DamageTypes.BAD_RESPAWN_POINT)
                || SimulatedExplosion.isApplyingExplosionDamage()
                || EnergyWaveExplosion.isApplyingExplosionDamage()) {
            return true;
        }
        String msgId = source.getMsgId();
        if (msgId != null && msgId.toLowerCase(Locale.ROOT).contains("explosion")) {
            return true;
        }
        return source.typeHolder().unwrapKey()
                .map(key -> key.location().getPath().toLowerCase(Locale.ROOT).contains("explosion"))
                .orElse(false);
    }

    private static boolean isAreaDamageSource(DamageSource source) {
        return isExplosionDamageSource(source)
                || source.is(DamageTypes.DRAGON_BREATH)
                || source.getDirectEntity() instanceof AreaEffectCloud
                || source.is(ModDamageTypes.GLAUCUS_AOE_DAMAGE)
                || source.is(ModDamageTypes.SIPHON_DAMAGE);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);
        }
        return hurtFromPart(this.headPart, source, amount);
    }

    @Override
    public void die(DamageSource cause) {
        releaseActiveChargingMaelstrom();
        super.die(cause);
        if (this.level() instanceof ServerLevel sl) {
            for (GlaucusMaelstromEntity orb : sl.getEntities(
                    EntityTypeTest.forClass(GlaucusMaelstromEntity.class), vortex -> vortex.getOwner() == this)) {
                orb.onOwnerDeath();
            }
        }
    }

    /**
     * 从头部开始每隔 2 tick 向尾部依次碎裂，碎裂声跟随各节点位置，尾尖与最后一次冲击波同步。
     */
    @Override
    protected void tickDeath() {
        this.deathTime++;
        int elapsed = this.deathTime - 1;
        if (elapsed >= 0 && elapsed % GlaucusKinematics.DEATH_NODE_INTERVAL_TICKS == 0) {
            int nodeIdx = elapsed / GlaucusKinematics.DEATH_NODE_INTERVAL_TICKS;
            if (nodeIdx >= 0 && nodeIdx < GlaucusKinematics.DEATH_NODE_COUNT
                    && this.level() instanceof ServerLevel sl) {
                triggerDeathNodeShatterFx(sl, nodeIdx);
            }
        }
        if (this.deathTime >= GlaucusKinematics.DEATH_TOTAL_TICKS
                && !this.level().isClientSide()
                && !this.isRemoved()) {
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    private void triggerDeathNodeShatterFx(ServerLevel sl, int nodeIdx) {
        GlaucusKinematics.NodePose pose = nodeIdx == 0 ? this.headPose : this.segments[nodeIdx - 1];
        float scale = nodeIdx == 0
                ? GlaucusKinematics.HEAD_SCALE
                : GlaucusKinematics.segmentRelScale(nodeIdx - 1);
        double spread = Math.max(0.30D, 0.72D * scale * GlaucusKinematics.WORLD_SCALE);
        int flameCount = nodeIdx == 0 ? 18 : Math.max(4, Math.round(10.0F * scale));
        int sparkCount = nodeIdx == 0 ? 22 : Math.max(5, Math.round(12.0F * scale));

        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pose.x, pose.y, pose.z,
                flameCount, spread, spread, spread, 0.14D);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pose.x, pose.y, pose.z,
                sparkCount, spread * 1.15D, spread * 1.15D, spread * 1.15D, 0.18D);
        sl.sendParticles(ParticleTypes.END_ROD, pose.x, pose.y, pose.z,
                Math.max(2, flameCount / 3), spread * 0.8D, spread * 0.8D, spread * 0.8D, 0.08D);

        if (nodeIdx == 0 || nodeIdx == GlaucusKinematics.DEATH_NODE_COUNT - 1) {
            sl.sendParticles(ParticleTypes.SONIC_BOOM, pose.x, pose.y, pose.z, 1, 0, 0, 0, 0);
        }

        // 前/后悬浮鳍所在体节碎裂时，同步在左右两侧鳍盘位置爆发晶刃碎屑
        int segIdx = nodeIdx - 1;
        if (segIdx == GlaucusFinLayout.FORE.segment() || segIdx == GlaucusFinLayout.HIND.segment()) {
            boolean isHind = segIdx == GlaucusFinLayout.HIND.segment();
            GlaucusFinLayout fin = isHind ? GlaucusFinLayout.HIND : GlaucusFinLayout.FORE;
            for (GlaucusFinLayout.FinContact c : fin.contactsAt(pose, getFinPosture(isHind, 1.0F))) {
                Vec3 center = c.center();
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, center.x, center.y, center.z,
                        14, 1.1D, 0.7D, 1.1D, 0.15D);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z,
                        18, 1.4D, 0.8D, 1.4D, 0.22D);
            }
        }

        if (nodeIdx == GlaucusKinematics.DEATH_NODE_COUNT - 1) {
            playSoundAt(pose.pos(), ModSounds.GLAUCUS_COLLAPSE.get(), 0.92F, 1.0F);
        } else {
            float t = nodeIdx / (float) (GlaucusKinematics.DEATH_NODE_COUNT - 1);
            playSoundAt(pose.pos(), ModSounds.GLAUCUS_SHATTER.get(), Mth.lerp(t, 0.48F, 0.32F),
                    Mth.lerp(t, 0.74F, 1.38F));
        }
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return ModSounds.GLAUCUS_HURT.get();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return ModSounds.GLAUCUS_DEATH.get();
    }

    @Override
    protected float getSoundVolume() {
        return 0.85F;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("GlaucusPhase", getPhase());
        tag.putInt("GlaucusPhaseTicks", this.phaseTicks);
        tag.putInt("OrbitDir", this.orbitDirection);
        if (this.homeAnchorSet) {
            tag.putDouble("HomeX", this.homeAnchor.x);
            tag.putDouble("HomeY", this.homeAnchor.y);
            tag.putDouble("HomeZ", this.homeAnchor.z);
        }
        if (GlaucusKinematics.isValidAnchor(this.conglobulateAnchor)) {
            tag.putDouble("ConglobulateX", this.conglobulateAnchor.x);
            tag.putDouble("ConglobulateY", this.conglobulateAnchor.y);
            tag.putDouble("ConglobulateZ", this.conglobulateAnchor.z);
        }
        if (this.activeChargingMaelstromUuid != null) {
            tag.putUUID("ChargingMaelstrom", this.activeChargingMaelstromUuid);
        }
        if (this.entranceInitiatorUuid != null) {
            tag.putUUID("EntranceInitiator", this.entranceInitiatorUuid);
        }
        tag.putDouble("GlaucusMaxHealth", this.getMaxHealth());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        double savedMaxHealth = tag.contains("GlaucusMaxHealth", 99)
                ? tag.getDouble("GlaucusMaxHealth") : Double.NaN;
        float savedHealth = tag.contains("Health", 99) ? tag.getFloat("Health") : Float.NaN;
        super.readAdditionalSaveData(tag);
        // 读档后按“旧最大值 -> 新配置最大值”的比例恢复生命，避免属性默认值先把当前血量截断
        if (Double.isFinite(savedMaxHealth) && savedMaxHealth > 0.0D) {
            this.previousMaxHealthForConfig = savedMaxHealth;
        }
        if (Float.isFinite(savedHealth) && savedHealth >= 0.0F) {
            this.pendingRestoredHealth = savedHealth;
        }
        this.configAttributesApplied = false;
        this.appliedConfigMaxHealth = Double.NaN;
        this.appliedConfigAttackDamage = Double.NaN;
        this.entranceInitiatorUuid = tag.hasUUID("EntranceInitiator") ? tag.getUUID("EntranceInitiator") : null;
        if (tag.contains("GlaucusPhase")) {
            int savedPhase = tag.getInt("GlaucusPhase");
            if (savedPhase != PHASE_ENTRANCE && (savedPhase < PHASE_IDLE || savedPhase >= COMBAT_PHASE_COUNT)) {
                savedPhase = PHASE_IDLE;
            }
            this.entityData.set(DATA_PHASE, savedPhase);
        }
        if (tag.contains("GlaucusPhaseTicks")) {
            this.phaseTicks = Math.max(0, tag.getInt("GlaucusPhaseTicks"));
            this.entityData.set(DATA_PHASE_TICKS, this.phaseTicks);
        }
        if (tag.contains("OrbitDir")) {
            this.orbitDirection = tag.getInt("OrbitDir") >= 0 ? 1 : -1;
        }
        if (tag.contains("HomeX")) {
            this.homeAnchor = new Vec3(tag.getDouble("HomeX"), tag.getDouble("HomeY"), tag.getDouble("HomeZ"));
            this.homeAnchorSet = true;
        }
        if (tag.contains("ConglobulateX", 99)
                && tag.contains("ConglobulateY", 99)
                && tag.contains("ConglobulateZ", 99)) {
            Vec3 loadedAnchor = new Vec3(
                    tag.getDouble("ConglobulateX"), tag.getDouble("ConglobulateY"), tag.getDouble("ConglobulateZ"));
            this.conglobulateAnchor = GlaucusKinematics.isValidAnchor(loadedAnchor) ? loadedAnchor : null;
        } else {
            this.conglobulateAnchor = null;
        }
        this.activeChargingMaelstromUuid = tag.hasUUID("ChargingMaelstrom") ? tag.getUUID("ChargingMaelstrom") : null;
        if (this.hasCustomName()) {
            this.bossEvent.setName(this.getDisplayName());
        }
    }
}
