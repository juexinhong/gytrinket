package com.gytrinket.gytrinket.client.effect.reflectshield;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 反射护盾模块（Reflexive Shields）专属 3D 视觉特效管理器。
 * <p>
 * 严格仿照《新星漂移》（Nova Drift）{@code retaliationShield} / {@code oBurstRetaliate} / {@code oRetaliateBurst}
 * 的实机参数与动力学公式，并以真 3D 体积重构：
 * <ul>
 *   <li><b>主电光长矛</b>（{@code sRetaliationLanceShield}，原图 546×44px 半宽，原始长半宽比 12.41:1）：
 *       初值 {@code sx = sy = 0.2}，{@code scaleRateY / scaleRateX ≈ 0.48}，
 *       线性减速 {@code scaleDecayX = 0.075 * scaleRateX}、{@code scaleDecayY = 0.12 * scaleRateY}；
 *       宽度在第 8.3 帧先达峰值随后迅速收窄成锐利光针，长度在第 13.3 帧达峰值，第 15 帧开始淡出；</li>
 *   <li><b>外层漫射电光鞘</b>（{@code sRetaliationDiffuseBlue}，原图 436×48px 半宽，长半宽比 9.08:1）：
 *       {@code scaleDecayX = 0.0675 * scaleRateX}、{@code scaleDecayY = 0.10 * scaleRateY}、
 *       第 17 帧开始以 {@code alpha = 0.6} 淡出，形成略晚消散的纤长电蓝余晖；</li>
 *   <li><b>原点爆裂闪球</b>（{@code oRetaliateBurst} / {@code sRetaliationBurstShield}）：
 *       命中瞬间满尺寸迸发并随 {@code decayRate *= 1.025} 加速向内坍缩（20 帧内干净收束）；</li>
 *   <li>已解除长宽上限约束，按传入反击长度自由比例缩放。</li>
 * </ul>
 */
public final class ReflectShieldVisualManager {

    /** Nova Drift 60 FPS 动画总帧数（主矛 15 帧满亮 + 约 8 帧淡出，漫射鞘 17 帧起淡出至 ~25 帧） */
    public static final float ND_TOTAL_FRAMES = 25.0f;
    /** 换算为 Minecraft 刻时的基础持续时间（10 ticks ≈ 0.50s，贴合 Nova Drift 利落瞬发手感） */
    public static final int BASE_DURATION_TICKS = 10;

    /** sRetaliationLanceShield 原图有效长度/半宽比（546px / 52px 含亮边轮廓，还原实机饱满纤长观感） */
    private static final float MAIN_SPRITE_LEN_TO_HW = 546.0f / 52.0f;
    /** sRetaliationDiffuseBlue 原图有效长度/半宽比（436px / 54px） */
    private static final float DIFF_SPRITE_LEN_TO_HW = 436.0f / 54.0f;

    // Nova Drift retaliationShield 实机公式常数
    private static final float INIT_SCALE = 0.20f;
    private static final float MAIN_DECAY_X = 0.075f;
    private static final float MAIN_DECAY_Y = 0.120f;
    private static final float MAIN_FADE_START_FRAME = 15.0f;
    private static final float MAIN_FADE_RATE = 0.12f;

    private static final float DIFF_DECAY_X = 0.0675f;
    private static final float DIFF_DECAY_Y = 0.100f;
    private static final float DIFF_FADE_START_FRAME = 17.0f;
    private static final float DIFF_FADE_RATE = 0.095f;
    private static final float DIFF_BASE_ALPHA = 0.60f;

    private static final float BURST_GROWTH_BASE = 1.025f;
    private static final float BURST_END_FRAME = 20.0f;

    private static final List<ReflectWaveData> waves = new ArrayList<>();

    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;

    private ReflectShieldVisualManager() {}

    public static void addReflectWave(double x, double y, double z,
                                      double dirX, double dirY, double dirZ,
                                      double length, int positionSyncEntityId, double offsetDistance) {
        addReflectWave(x, y, z, dirX, dirY, dirZ, length, -1.0, positionSyncEntityId, offsetDistance, -1);
    }

    public static void addReflectWave(double x, double y, double z,
                                      double dirX, double dirY, double dirZ,
                                      double length, int positionSyncEntityId, double offsetDistance,
                                      int durationOverrideTicks) {
        addReflectWave(x, y, z, dirX, dirY, dirZ, length, -1.0, positionSyncEntityId, offsetDistance, durationOverrideTicks);
    }

    public static void addReflectWave(double x, double y, double z,
                                      double dirX, double dirY, double dirZ,
                                      double length, double sizeScaleOverride,
                                      int positionSyncEntityId, double offsetDistance,
                                      int durationOverrideTicks) {
        long currentTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;
        // 解除长度上限，仅保留最小可见下限
        float targetLen = (float) Math.max(length, 0.8);
        // 严格采用服务端按 Nova Drift oBurstRetaliate 换算的精确 sizeScale = 0.07 * growthRatio；
        // 未传入时（如 /dev 调试指令）按默认基础长度 1.0 反推 growthRatio = max(0, targetLen - 1.0)
        float sizeScale = (sizeScaleOverride >= 0.0 && Double.isFinite(sizeScaleOverride))
                ? (float) sizeScaleOverride
                : 0.07f * Math.max(0.0f, targetLen - 1.0f);

        int durationTicks = durationOverrideTicks > 0
                ? durationOverrideTicks
                : BASE_DURATION_TICKS + Math.min(8, Math.round(targetLen * 0.18f));
        float seed = ThreadLocalRandom.current().nextFloat();

        Vec3 dir = new Vec3(dirX, dirY, dirZ);
        dir = dir.lengthSqr() < 1e-8 ? new Vec3(0, 0, 1) : dir.normalize();

        waves.add(new ReflectWaveData(
                positionSyncEntityId,
                x, y, z,
                dir.x, dir.y, dir.z,
                currentTime, durationTicks,
                targetLen, sizeScale,
                (float) offsetDistance,
                seed
        ));
    }

    public static void clear() {
        waves.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
    }

    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (ShaderModCompat.isRenderingShadows()) return;

        long currentTime = mc.level.getGameTime();
        waves.removeIf(w -> w.isExpired(currentTime));
        if (waves.isEmpty()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                ReflectShieldVolumetricRenderer.renderWavesIris(
                        event, waves,
                        savedProjectionMatrix, savedModelViewMatrix, savedPoseStackMatrix);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            ReflectShieldVolumetricRenderer.renderWavesVanilla(event, waves);
        }
    }

    public static float getProgress(ReflectWaveData wave, long currentTime, float partialTick) {
        return Mth.clamp((currentTime - wave.startTime + partialTick) / (float) Math.max(1, wave.durationTicks), 0.0f, 1.0f);
    }

    /**
     * 按 Nova Drift {@code oBurstRetaliate_Step_0} 与 {@code oRetaliateBurst_Step_2} 连续积分公式
     * 计算当前帧的主矛尺寸、漫射鞘尺寸与原点爆裂球半径。
     */
    public static ReflectAnim computeAnimation(float progress, float targetLen, float sizeScale) {
        float f = Mth.clamp(progress, 0.0f, 1.0f) * ND_TOTAL_FRAMES;

        // Nova Drift retaliationShield:
        // scaleRateX = (0.2 * 0.2 + sizeScale), scaleRateY = (0.075 * 0.2 + 0.5 * sizeScale)
        float rx0 = 0.04f + sizeScale;
        float ry0 = 0.015f + 0.50f * sizeScale;

        // 主矛峰值 X 在 f = 1 / 0.075 = 13.333 帧；以此归一化使峰值长度精确等于 targetLen（无长宽硬上限）
        float fPeakX = 1.0f / MAIN_DECAY_X;
        float sxPeak = INIT_SCALE + rx0 * (fPeakX - 0.5f * MAIN_DECAY_X * fPeakX * fPeakX);
        float invPeak = 1.0f / Math.max(sxPeak, 1e-4f);

        // 1) 主矛（sRetaliationLanceShield）：先猛烈冲出，Y 轴在 8.33 帧先达峰随后迅速收细成锐利光针
        float sxMain = Math.max(0.0f, INIT_SCALE + rx0 * (f - 0.5f * MAIN_DECAY_X * f * f));
        float syMain = Math.max(0.0f, INIT_SCALE + ry0 * (f - 0.5f * MAIN_DECAY_Y * f * f));
        float mainLen = targetLen * (sxMain * invPeak);
        float mainHW  = (targetLen / MAIN_SPRITE_LEN_TO_HW) * (syMain * invPeak);
        float mainAlpha = f <= MAIN_FADE_START_FRAME
                ? 1.0f
                : Mth.clamp(1.0f - (f - MAIN_FADE_START_FRAME) * MAIN_FADE_RATE, 0.0f, 1.0f);
        if (syMain <= 1e-4f) {
            mainAlpha = 0.0f;
        }

        // 2) 外层漫射电光鞘（sRetaliationDiffuseBlue）：衰减更缓（0.0675 / 0.10），略宽略晚消散
        float sxDiff = Math.max(0.0f, INIT_SCALE + rx0 * (f - 0.5f * DIFF_DECAY_X * f * f));
        float syDiff = Math.max(0.0f, INIT_SCALE + ry0 * (f - 0.5f * DIFF_DECAY_Y * f * f));
        float diffLen = targetLen * (sxDiff * invPeak) * 0.90f;
        float diffHW  = (targetLen / DIFF_SPRITE_LEN_TO_HW) * (syDiff * invPeak);
        float diffAlpha = DIFF_BASE_ALPHA * (f <= DIFF_FADE_START_FRAME
                ? 1.0f
                : Mth.clamp(1.0f - (f - DIFF_FADE_START_FRAME) * DIFF_FADE_RATE, 0.0f, 1.0f));
        if (syDiff <= 1e-4f) {
            diffAlpha = 0.0f;
        }

        // 3) 原点 3D 爆裂闪球（oRetaliateBurst / sRetaliationBurstShield）：
        // 命中瞬间满尺寸迸发，随后按 decayRate *= 1.025 加速向内坍缩收束（绝不膨胀成大圆环）
        float fPeakY = 1.0f / MAIN_DECAY_Y;
        float syPeak = INIT_SCALE + ry0 * (fPeakY - 0.5f * MAIN_DECAY_Y * fPeakY * fPeakY);
        float mainPeakHW = (targetLen / MAIN_SPRITE_LEN_TO_HW) * (syPeak * invPeak);

        float burstRadius = 0.0f;
        float burstAlpha = 0.0f;
        if (f < BURST_END_FRAME) {
            // 几何级数求和对应 Nova Drift: scale -= d; d *= 1.025
            float denom = (float) (Math.pow(BURST_GROWTH_BASE, BURST_END_FRAME) - 1.0);
            float shrinkFrac = (float) ((Math.pow(BURST_GROWTH_BASE, f) - 1.0) / denom);
            float rem = Mth.clamp(1.0f - shrinkFrac, 0.0f, 1.0f);
            float burstR0 = mainPeakHW * 1.85f;
            burstRadius = burstR0 * (0.12f + 0.88f * rem);
            burstAlpha = Mth.clamp((float) Math.pow(rem, 0.65), 0.0f, 1.0f);
        }

        return new ReflectAnim(
                mainHW, mainLen, mainAlpha,
                diffHW, diffLen, diffAlpha,
                burstRadius, burstAlpha
        );
    }

    public static WaveTransform resolveTransform(ReflectWaveData wave, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 dir = new Vec3(wave.dirX, wave.dirY, wave.dirZ).normalize();
        if (mc.level != null && wave.positionSyncEntityId >= 0) {
            Entity entity = mc.level.getEntity(wave.positionSyncEntityId);
            if (entity != null && entity.isAlive()) {
                Vec3 basePos = new Vec3(
                        Mth.lerp(partialTick, entity.xOld, entity.getX()),
                        Mth.lerp(partialTick, entity.yOld, entity.getY()) + entity.getBbHeight() / 1.5,
                        Mth.lerp(partialTick, entity.zOld, entity.getZ())
                );
                return new WaveTransform(basePos.add(dir.scale(wave.offsetDistance)), dir);
            }
        }
        return new WaveTransform(new Vec3(wave.x, wave.y, wave.z), dir);
    }

    public record WaveTransform(Vec3 position, Vec3 direction) {}

    public record ReflectAnim(float mainHW, float mainLen, float mainAlpha,
                              float diffHW, float diffLen, float diffAlpha,
                              float burstRadius, float burstAlpha) {}

    public static final class ReflectWaveData {
        public final int positionSyncEntityId;
        public final double x, y, z;
        public final double dirX, dirY, dirZ;
        public final long startTime;
        public final int durationTicks;
        public final float targetLen;
        public final float sizeScale;
        public final float offsetDistance;
        public final float seed;

        public ReflectWaveData(int positionSyncEntityId,
                               double x, double y, double z,
                               double dirX, double dirY, double dirZ,
                               long startTime, int durationTicks,
                               float targetLen, float sizeScale,
                               float offsetDistance, float seed) {
            this.positionSyncEntityId = positionSyncEntityId;
            this.x = x; this.y = y; this.z = z;
            this.dirX = dirX; this.dirY = dirY; this.dirZ = dirZ;
            this.startTime = startTime;
            this.durationTicks = durationTicks;
            this.targetLen = targetLen;
            this.sizeScale = sizeScale;
            this.offsetDistance = offsetDistance;
            this.seed = seed;
        }

        public boolean isExpired(long currentTime) {
            return currentTime - startTime >= durationTicks;
        }
    }
}
