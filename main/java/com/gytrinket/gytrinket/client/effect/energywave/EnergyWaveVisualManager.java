package com.gytrinket.gytrinket.client.effect.energywave;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.core.entity.construct.swarm.client.EnergyWaveVolumetricRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 能量波视觉特效公共管理器。
 * <p>
 * 统一管理蜂群和能量波爆炸的视觉特效，支持着色器和矢量两种渲染后端。
 * 光影模式下使用体积渲染器，通过保存/恢复矩阵兼容Iris composite pass。
 */
public class EnergyWaveVisualManager {

    // ===== 动画常量 =====
    public static final int GROWTH_TICKS = 3;
    public static final int EXPAND_TICKS = 8;
    public static final int TOTAL_DURATION_TICKS = GROWTH_TICKS + EXPAND_TICKS;
    public static final float END_SCALE = 3.5f;

    /** 默认颜色方案：通透金阳炽焰色系（白炽日金 → 亮琥珀金 → 炽橘橙 → 熔岩赤橙，杜绝发粉/发脏） */
    private static final float[] DEFAULT_COLORS = {
        1.00f, 0.95f, 0.34f, 1.00f,  // center: radiant sunlight gold-yellow (blazing solar white at root)
        1.00f, 0.66f, 0.08f, 0.94f,  // color: luminous golden amber-orange
        0.98f, 0.28f, 0.03f, 0.84f,  // outer: rich molten crimson-orange tip (zero salmon-pink)
        1.00f, 0.46f, 0.05f, 0.70f   // bloom: warm golden-tangerine outer aura
    };

    /** 蓝色颜色方案：亮蓝→深蓝→蓝紫 */
    private static final float[] BLUE_COLORS = {
        0.3f, 0.7f, 1.0f, 1.0f,   // center: bright sky blue
        0.2f, 0.4f, 0.95f, 0.8f,  // color: medium blue
        0.4f, 0.15f, 0.85f, 0.7f, // outer: blue-purple
        0.4f, 0.15f, 0.85f, 0.7f  // bloom: blue-purple
    };

    /**
     * 获取颜色方案
     * @param colorType 0 = 默认（黄橙红），1 = 蓝色系
     */
    private static float[] getColors(int colorType) {
        return colorType == 1 ? BLUE_COLORS : DEFAULT_COLORS;
    }

    // ===== 蜂群默认参数 =====
    private static final float SWARM_SIZE_SCALE = 0.25f;
    private static final float SWARM_WIDTH_COEFF = 1.2f;
    private static final float SWARM_LENGTH_COEFF = 14.0f;
    private static final float SWARM_CENTER_WIDTH_MULT = 0.8f;
    private static final float SWARM_CENTER_LENGTH_MULT = 0.8f;
    private static final float SWARM_COLOR_WIDTH_MULT = 1.1f;
    private static final float SWARM_COLOR_LENGTH_MULT = 1.2f;
    private static final float SWARM_OUTER_WIDTH_MULT = 1.2f;
    private static final float SWARM_OUTER_LENGTH_MULT = 1.5f;

    // ===== 爆炸参数 =====
    private static final float EXPLOSION_END_SCALE = 1.2f;

    // ===== 能量波统一机制 =====
    /** 所有能量波的长度极限（格），同时也是攻击范围极限 */
    public static final double WAVE_LENGTH_CAP = 20.0;

    /**
     * 能量波前移量（格），随长度增加而增加：0长度对应0，长度极限20格对应1。
     * 抵消波后泛光后移感，并避免短波时相机处于波内外中间态产生视觉错误。
     * 伤害范围长度需加上该前移量（与能量波使用同一长度计算）以对齐能量波尖端。
     */
    public static double computeForwardShift(double length) {
        return Math.min(length, WAVE_LENGTH_CAP) / WAVE_LENGTH_CAP;
    }

    // ===== 焰矛动态透明度：长度0时正常（初始），长度达10格时降到最低 =====
    /** 焰矛波透明度完全消退对应的长度（格） */
    public static final float SPEAR_ALPHA_FULL_LENGTH = 10.0f;
    /** 初始（长度0）透明度（正常） */
    private static final float SPEAR_ALPHA_NORMAL_CENTER = 1.0f;
    private static final float SPEAR_ALPHA_NORMAL_COLOR = 0.8f;
    private static final float SPEAR_ALPHA_NORMAL_OUTER = 0.7f;
    private static final float SPEAR_ALPHA_NORMAL_BLOOM = 0.7f;
    /** 最低透明度（长度≥10格时） */
    private static final float SPEAR_ALPHA_MIN_CENTER = 0.4f;
    private static final float SPEAR_ALPHA_MIN_COLOR = 0.4f;
    private static final float SPEAR_ALPHA_MIN_OUTER = 0.35f;
    private static final float SPEAR_ALPHA_MIN_BLOOM = 0.4f;

    /**
     * 根据长度计算焰矛波各层透明度：长度0为正常，随长度增加线性降低，长度≥10格时降到最低。
     */
    private static float[] computeSpearAlphas(float length) {
        float t = Math.min(length / SPEAR_ALPHA_FULL_LENGTH, 1.0f);
        return new float[]{
            SPEAR_ALPHA_NORMAL_CENTER + (SPEAR_ALPHA_MIN_CENTER - SPEAR_ALPHA_NORMAL_CENTER) * t,
            SPEAR_ALPHA_NORMAL_COLOR + (SPEAR_ALPHA_MIN_COLOR - SPEAR_ALPHA_NORMAL_COLOR) * t,
            SPEAR_ALPHA_NORMAL_OUTER + (SPEAR_ALPHA_MIN_OUTER - SPEAR_ALPHA_NORMAL_OUTER) * t,
            SPEAR_ALPHA_NORMAL_BLOOM + (SPEAR_ALPHA_MIN_BLOOM - SPEAR_ALPHA_NORMAL_BLOOM) * t
        };
    }

    /**
     * 能量波宽度 = 长度/20（长宽比 1:20），宽度极限 = 长度/12。
     * 宽度跟随能量波机制动态变化。
     */
    public static double waveWidth(double length) {
        return Math.min(length / 20.0, length / 12.0);
    }

    private static final List<WaveVisualData> waves = new CopyOnWriteArrayList<>();

    /** 动态能量波：ID（如玩家实体ID）→ 波数据 */
    private static final Map<Integer, WaveVisualData> DYNAMIC_WAVES = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 添加或更新一个动态能量波（焰矛等持续武器）。
     * 单个能量波可随时动态改变自身长度、宽度与朝向。
     *
     * @param id     唯一标识（通常为玩家实体ID）
     * @param length 长度（格）
     * @param width  宽度（格）
     */
    public static void addOrUpdateDynamicWave(int id, double x, double y, double z,
                                              double dirX, double dirY, double dirZ,
                                              double length, double width) {
        WaveVisualData existing = DYNAMIC_WAVES.get(id);
        if (existing != null) {
            existing.updateDynamic(new Vec3(x, y, z), new Vec3(dirX, dirY, dirZ), (float) length, (float) width);
            return;
        }

        long currentTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;
        float len = (float) Math.min(length, WAVE_LENGTH_CAP);
        // 宽度直接使用服务端传入值（有限穿透时长度缩短但宽度不降低）
        float hw = (float) Math.max(0, width);
        // 动态透明度：随长度增加透明度降低，长度达10格时降到最低
        float[] alphas = computeSpearAlphas(len);

        WaveVisualData wave = new WaveVisualData(
                -1, id, x, y, z, dirX, dirY, dirZ, false, currentTime,
                hw * 0.6f, len * 0.6f, hw * 0.8f, len * 0.8f, hw, len,
                0.9f, 0.9f, 0.0f, alphas[0],
                0.9f, 0.6f, 0.0f, alphas[1],
                0.9f, 0.35f, 0.0f, alphas[2],
                0.9f, 0.35f, 0.0f, alphas[3],
                1.0f, 72000, 0.0f
        );
        wave.dynamic = true;
        wave.len = len;
        wave.width = hw;
        DYNAMIC_WAVES.put(id, wave);
        waves.add(wave);
    }

    /**
     * 移除动态能量波。
     */
    public static void removeDynamicWave(int id) {
        WaveVisualData wave = DYNAMIC_WAVES.remove(id);
        if (wave != null) {
            waves.remove(wave);
        }
    }

    // ===== 光影兼容：保存的矩阵状态 =====
    // 在AFTER_PARTICLES（Iris composite之前）保存，在AFTER_LEVEL（composite之后）使用
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;

    /**
     * 添加蜂群能量波视觉（使用蜂群默认尺寸参数）
     */
    public static void addSwarmWave(int entityId, double x, double y, double z,
                                     double dirX, double dirY, double dirZ, boolean isRepair) {
        long currentTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;

        // 计算蜂群默认的目标尺寸（满生长时 currentScale = SWARM_SIZE_SCALE）
        float scale = SWARM_SIZE_SCALE;
        float targetCenterHW = SWARM_WIDTH_COEFF * scale * 0.1f * SWARM_CENTER_WIDTH_MULT;
        float targetCenterLen = SWARM_LENGTH_COEFF * scale * 0.1f * SWARM_CENTER_LENGTH_MULT;
        float targetColorHW = SWARM_WIDTH_COEFF * scale * 0.1f * SWARM_COLOR_WIDTH_MULT;
        float targetColorLen = SWARM_LENGTH_COEFF * scale * 0.1f * SWARM_COLOR_LENGTH_MULT;
        float targetOuterHW = SWARM_WIDTH_COEFF * scale * 0.1f * SWARM_OUTER_WIDTH_MULT;
        float targetOuterLen = SWARM_LENGTH_COEFF * scale * 0.1f * SWARM_OUTER_LENGTH_MULT;

        // 蜂群能量波一旦发出即固定在发射点与初始朝向，不再跟随蜂群转向或移动
        waves.add(new WaveVisualData(-1, -1, x, y, z, dirX, dirY, dirZ, isRepair, currentTime,
            targetCenterHW, targetCenterLen, targetColorHW, targetColorLen, targetOuterHW, targetOuterLen,
            DEFAULT_COLORS[0], DEFAULT_COLORS[1], DEFAULT_COLORS[2], DEFAULT_COLORS[3],
            DEFAULT_COLORS[4], DEFAULT_COLORS[5], DEFAULT_COLORS[6], DEFAULT_COLORS[7],
            DEFAULT_COLORS[8], DEFAULT_COLORS[9], DEFAULT_COLORS[10], DEFAULT_COLORS[11],
            DEFAULT_COLORS[12], DEFAULT_COLORS[13], DEFAULT_COLORS[14], DEFAULT_COLORS[15],
            END_SCALE, TOTAL_DURATION_TICKS, 0.0f  // 蜂群波尺寸小，使用基础持续时间，无偏移
        ));
    }

    /**
     * 添加能量波爆炸视觉（无位置同步，默认颜色）。
     */
    public static void addExplosionWave(double x, double y, double z,
                                         double dirX, double dirY, double dirZ,
                                         double splashLength) {
        addExplosionWave(x, y, z, dirX, dirY, dirZ, splashLength, -1, 0, 0.0);
    }

    /**
     * 添加能量波爆炸视觉（支持位置同步，默认颜色）。
     */
    public static void addExplosionWave(double x, double y, double z,
                                         double dirX, double dirY, double dirZ,
                                         double splashLength, int positionSyncEntityId) {
        addExplosionWave(x, y, z, dirX, dirY, dirZ, splashLength, positionSyncEntityId, 0, 0.0);
    }

    /**
     * 添加能量波爆炸视觉（支持位置同步和颜色）。
     */
    public static void addExplosionWave(double x, double y, double z,
                                         double dirX, double dirY, double dirZ,
                                         double splashLength, int positionSyncEntityId, int colorType) {
        addExplosionWave(x, y, z, dirX, dirY, dirZ, splashLength, positionSyncEntityId, colorType, 0.0);
    }

    /**
     * 添加能量波爆炸视觉（完整参数）。
     * 能量波长度 = 溅射长度（与伤害范围一致，长度极限20格），宽度 = 长度/16（宽度极限 = 长度/12）。
     * 波锚定在原点上，向前延伸至 原点+长度 处（尖端与伤害范围终点重合）。
     *
     * @param positionSyncEntityId 位置同步实体ID（-1 = 固定位置，>= 0 = 跟随实体位置但保持初始方向）
     * @param colorType            颜色方案（0 = 默认黄橙红，1 = 蓝色系）
     * @param offsetDistance        位置同步时的沿方向偏移距离（格）
     */
    public static void addExplosionWave(double x, double y, double z,
                                         double dirX, double dirY, double dirZ,
                                         double splashLength, int positionSyncEntityId, int colorType, double offsetDistance) {
        if (colorType == 1) {
            com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager.addReflectWave(
                    x, y, z, dirX, dirY, dirZ, splashLength, positionSyncEntityId, offsetDistance);
            return;
        }
        long currentTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;

        // 解除能量波爆炸长度与宽度硬上限，按有效溅射长度自由缩放
        double uncappedLen = Math.max(0.1, splashLength);
        double hw = waveWidth(uncappedLen);

        float targetCenterHW = (float) (hw * 0.60);
        float targetCenterLen = (float) (uncappedLen * 0.64);
        float targetColorHW = (float) (hw * 0.80);
        float targetColorLen = (float) (uncappedLen * 0.78);
        float targetOuterHW = (float) hw;
        float targetOuterLen = (float) uncappedLen;

        float[] colors = getColors(colorType);

        // 根据波大小动态计算持续时间（过大时平滑封顶持续时间，避免超长波滞留过久）
        int durationTicks = TOTAL_DURATION_TICKS + Math.min(12, Math.round(targetCenterLen * 0.5f));

        waves.add(new WaveVisualData(-1, positionSyncEntityId, x, y, z, dirX, dirY, dirZ, false, currentTime,
            targetCenterHW, targetCenterLen, targetColorHW, targetColorLen, targetOuterHW, targetOuterLen,
            colors[0], colors[1], colors[2], colors[3],     // center color
            colors[4], colors[5], colors[6], colors[7],     // color layer
            colors[8], colors[9], colors[10], colors[11],   // outer layer
            colors[12], colors[13], colors[14], colors[15], // bloom color
            EXPLOSION_END_SCALE, durationTicks, (float) offsetDistance
        ));
    }

    public static void clear() {
        waves.clear();
        DYNAMIC_WAVES.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
    }

    /**
     * 渲染事件处理器：自动分发到体积或矢量渲染器。
     * 光影模式下采用两阶段渲染（与1.20.1对齐）：
     * - AFTER_PARTICLES（Iris composite之前）：仅保存正确的矩阵，不渲染
     * - AFTER_LEVEL（Iris composite之后）：使用保存的矩阵渲染
     * <p>
     * 原因：AFTER_PARTICLES 阶段 Iris 的 shouldOverrideShaders()=true，
     * 未知着色器 apply() 的 TAIL 会调用 DepthColorStorage.disableDepthColor() 禁用 colorMask，
     * 导致颜色无法写入。AFTER_LEVEL 阶段 shouldOverrideShaders()=false，colorMask 不受影响。
     */
    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        // 阴影pass中跳过渲染
        if (ShaderModCompat.isRenderingShadows()) return;

        long currentTime = mc.level.getGameTime();
        waves.removeIf(w -> w.isExpired(currentTime));
        if (waves.isEmpty()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();

        if (shaderActive) {
            // 光影模式：两阶段矩阵保存/恢复（与1.20.1对齐）
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                EnergyWaveVolumetricRenderer.renderWavesWithSavedMatrices(
                        event, waves,
                        savedProjectionMatrix, savedModelViewMatrix, savedPoseStackMatrix);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            // 非光影模式：在 AFTER_WEATHER（云层之后）配合 SceneDepth 深度遮挡渲染，杜绝远方云层切割能量波
            EnergyWaveVolumetricRenderer.renderWaves(event, waves);
        }
    }

    /**
     * 获取蜂群实体的渲染位置和朝向（partialTick插值）
     */
    public static Vec3 resolveSwarmPosition(Entity swarm, float partialTick) {
        Vec3 dir = swarm.getLookAngle().normalize();
        double x = Mth.lerp(partialTick, swarm.xOld, swarm.getX()) + dir.x * 0.3;
        double y = Mth.lerp(partialTick, swarm.yOld, swarm.getY()) + swarm.getBbHeight() * 0.4 + dir.y * 0.3;
        double z = Mth.lerp(partialTick, swarm.zOld, swarm.getZ()) + dir.z * 0.3;
        return new Vec3(x, y, z);
    }

    /**
     * 解析波的原点和方向（支持实体跟随、位置同步和固定位置）
     * <p>
     * entityId >= 0：蜂群模式，同步位置和方向
     * positionSyncEntityId >= 0：位置同步模式，同步位置但保持初始方向
     * 其他：固定位置和方向
     */
    public static WaveTransform resolveTransform(WaveVisualData wave, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && wave.entityId >= 0) {
            Entity entity = mc.level.getEntity(wave.entityId);
            if (entity != null && entity.isAlive()) {
                Vec3 pos = resolveSwarmPosition(entity, partialTick);
                Vec3 dir = entity.getLookAngle().normalize();
                return new WaveTransform(pos, dir);
            }
        }
        // 位置同步模式：跟随实体位置，但保持初始方向，并沿方向应用偏移
        if (mc.level != null && wave.positionSyncEntityId >= 0) {
            Entity entity = mc.level.getEntity(wave.positionSyncEntityId);
            if (entity != null && entity.isAlive()) {
                Vec3 dir = new Vec3(wave.dirX, wave.dirY, wave.dirZ).normalize();
                Vec3 basePos = new Vec3(
                    Mth.lerp(partialTick, entity.xOld, entity.getX()),
                    Mth.lerp(partialTick, entity.yOld, entity.getY()) + entity.getBbHeight() / 2.0,
                    Mth.lerp(partialTick, entity.zOld, entity.getZ())
                );
                Vec3 pos = basePos.add(dir.scale(wave.offsetDistance));
                return new WaveTransform(pos, dir);
            }
        }
        Vec3 fixedPos = new Vec3(wave.x, wave.y, wave.z);
        Vec3 fixedDir = new Vec3(wave.dirX, wave.dirY, wave.dirZ).normalize();
        return new WaveTransform(fixedPos, fixedDir);
    }

    /**
     * 动态波客户端变换：锚定到归属玩家实体，用 xOld/x、yRotO/yRot 线性插值
     * （与光环渲染贴图同款防抖），位置为身高一半处朝向前 1 格。
     * 若归属实体不可用，回退到上一 tick 与当前 tick 的插值。
     */
    public static WaveTransform resolveDynamicTransform(WaveVisualData wave, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && wave.isDynamic() && wave.positionSyncEntityId >= 0) {
            Entity entity = mc.level.getEntity(wave.positionSyncEntityId);
            if (entity instanceof LivingEntity living) {
                double px = Mth.lerp(partialTick, entity.xOld, entity.getX());
                double py = Mth.lerp(partialTick, entity.yOld, entity.getY()) + entity.getBbHeight() * 0.5;
                double pz = Mth.lerp(partialTick, entity.zOld, entity.getZ());

                float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
                float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
                float yawRad = yaw * (float) Math.PI / 180.0f;
                float pitchRad = pitch * (float) Math.PI / 180.0f;
                Vec3 dir = new Vec3(
                        -Math.sin(yawRad) * Math.cos(pitchRad),
                        -Math.sin(pitchRad),
                        Math.cos(yawRad) * Math.cos(pitchRad)
                ).normalize();

                Vec3 pos = new Vec3(px, py, pz).add(dir.scale(1.0));
                return new WaveTransform(pos, dir);
            }
        }
        if (wave.isDynamic() && wave.hasPrev) {
            Vec3 pos = new Vec3(
                    Mth.lerp(partialTick, wave.prevX, wave.x),
                    Mth.lerp(partialTick, wave.prevY, wave.y),
                    Mth.lerp(partialTick, wave.prevZ, wave.z)
            );
            Vec3 dir = new Vec3(
                    Mth.lerp(partialTick, wave.prevDirX, wave.dirX),
                    Mth.lerp(partialTick, wave.prevDirY, wave.dirY),
                    Mth.lerp(partialTick, wave.prevDirZ, wave.dirZ)
            );
            if (dir.lengthSqr() < 1e-8) {
                dir = new Vec3(wave.dirX, wave.dirY, wave.dirZ);
            }
            dir = dir.normalize();
            return new WaveTransform(pos, dir);
        }
        Vec3 pos = new Vec3(wave.x, wave.y, wave.z);
        Vec3 dir = new Vec3(wave.dirX, wave.dirY, wave.dirZ).normalize();
        return new WaveTransform(pos, dir);
    }

    /**
     * 计算动画进度
     */
    public static float getProgress(WaveVisualData wave, long currentTime, float partialTick) {
        return Math.min((currentTime - wave.startTime + partialTick) / (float) wave.durationTicks, 1.0f);
    }

    /**
     * 计算生长和膨胀阶段进度
     *
     * @param totalProgress 总进度（0~1）
     * @param durationTicks 该波的总持续时间（ticks）
     * @param endScale      膨胀阶段最终缩放倍率
     */
    public static AnimationState computeAnimation(float totalProgress, int durationTicks, float endScale) {
        // 保持原始的生长/膨胀比例（3:8）
        float growthFraction = (float) GROWTH_TICKS / TOTAL_DURATION_TICKS;
        float expandFraction = (float) EXPAND_TICKS / TOTAL_DURATION_TICKS;

        float growthProgress = Math.min(totalProgress / growthFraction, 1.0f);
        float expandProgress = totalProgress > growthFraction
            ? (totalProgress - growthFraction) / expandFraction
            : 0.0f;
        expandProgress = Math.min(expandProgress, 1.0f);

        // 生长阶段：尺寸从0到1；膨胀阶段：尺寸从1到endScale
        float sizeMultiplier = growthProgress < 1.0f
            ? growthProgress
            : 1.0f + (endScale - 1.0f) * expandProgress;

        float fadeAlpha = expandProgress > 0 ? 1.0f - expandProgress : 1.0f;
        float darkenFactor = expandProgress > 0 ? 1.0f - expandProgress * 0.5f : 1.0f;

        return new AnimationState(sizeMultiplier, fadeAlpha, darkenFactor);
    }

    public static Vec3 findUp(Vec3 forward) {
        Vec3 up = new Vec3(0, 1, 0);
        if (Math.abs(forward.dot(up)) > 0.99) {
            up = new Vec3(1, 0, 0);
        }
        return up.subtract(forward.scale(forward.dot(up))).normalize();
    }

    // ===== 数据类 =====

    public record WaveTransform(Vec3 position, Vec3 direction) {}

    public record AnimationState(float sizeMultiplier, float fadeAlpha, float darkenFactor) {}

    public static class WaveVisualData {
        public final int entityId; // -1 = 固定位置（蜂群模式：>= 0 同步位置和方向）
        public final int positionSyncEntityId; // -1 = 固定位置，>= 0 = 同步位置但保持初始方向
        public double x, y, z;
        public double dirX, dirY, dirZ;
        public final boolean isRepair;
        public long startTime;

        // 目标尺寸（满生长时的尺寸，膨胀阶段在此基础上 × endScale）
        public float targetCenterHW, targetCenterLen;
        public float targetColorHW, targetColorLen;
        public float targetOuterHW, targetOuterLen;

        // 层颜色
        public final float centerR, centerG, centerB;
        public float centerAlpha;
        public final float colorR, colorG, colorB;
        public float colorAlpha;
        public final float outerR, outerG, outerB;
        public float outerAlpha;
        public final float bloomR, bloomG, bloomB;
        public float bloomAlpha;

        // 膨胀阶段最终缩放倍率
        public float endScale;

        // 该波的总持续时间（ticks），根据波大小动态计算
        public int durationTicks;

        // 位置同步时的沿方向偏移距离（格）
        public final float offsetDistance;

        /** 动态能量波：可随时更新长度/宽度/朝向，不随时间消退 */
        public boolean dynamic = false;

        // 动态波插值：上一 tick 的位置/朝向（客户端线性插值，消除旋转卡顿）
        public double prevX, prevY, prevZ;
        public double prevDirX, prevDirY, prevDirZ;
        public boolean hasPrev = false;

        // 动态波长度/宽度（当前与上一 tick），用于渲染时平滑尺寸变化
        public float len, width;
        public float prevLen, prevWidth;
        // 客户端显示长度/宽度（向目标缓动，消除充能/消退时的长度抖动）
        public float displayLen, displayWidth;
        public boolean displayInitialized = false;

        public WaveVisualData(int entityId, int positionSyncEntityId, double x, double y, double z,
                              double dirX, double dirY, double dirZ,
                              boolean isRepair, long startTime,
                              float targetCenterHW, float targetCenterLen,
                              float targetColorHW, float targetColorLen,
                              float targetOuterHW, float targetOuterLen,
                              float centerR, float centerG, float centerB, float centerAlpha,
                              float colorR, float colorG, float colorB, float colorAlpha,
                              float outerR, float outerG, float outerB, float outerAlpha,
                              float bloomR, float bloomG, float bloomB, float bloomAlpha,
                              float endScale, int durationTicks, float offsetDistance) {
            this.entityId = entityId;
            this.positionSyncEntityId = positionSyncEntityId;
            this.x = x; this.y = y; this.z = z;
            this.dirX = dirX; this.dirY = dirY; this.dirZ = dirZ;
            this.isRepair = isRepair;
            this.startTime = startTime;
            this.targetCenterHW = targetCenterHW; this.targetCenterLen = targetCenterLen;
            this.targetColorHW = targetColorHW; this.targetColorLen = targetColorLen;
            this.targetOuterHW = targetOuterHW; this.targetOuterLen = targetOuterLen;
            this.centerR = centerR; this.centerG = centerG; this.centerB = centerB; this.centerAlpha = centerAlpha;
            this.colorR = colorR; this.colorG = colorG; this.colorB = colorB; this.colorAlpha = colorAlpha;
            this.outerR = outerR; this.outerG = outerG; this.outerB = outerB; this.outerAlpha = outerAlpha;
            this.bloomR = bloomR; this.bloomG = bloomG; this.bloomB = bloomB; this.bloomAlpha = bloomAlpha;
            this.endScale = endScale;
            this.durationTicks = durationTicks;
            this.offsetDistance = offsetDistance;
        }

        public boolean isDynamic() {
            return dynamic;
        }

        /**
         * 动态更新：位置、朝向、长度与宽度（用于焰矛等持续武器）。
         * 长度极限 20 格，宽度 = 长度/16（宽度极限 = 长度/12）。
         * 波锚定在原点（发射点），向前延伸至 原点+长度 处，尖端与伤害范围终点重合。
         */
        public void updateDynamic(Vec3 pos, Vec3 dir, float length, float width) {
            // 保存上一 tick 状态用于客户端插值
            this.prevX = this.x; this.prevY = this.y; this.prevZ = this.z;
            this.prevDirX = this.dirX; this.prevDirY = this.dirY; this.prevDirZ = this.dirZ;
            this.prevLen = this.len; this.prevWidth = this.width;
            this.hasPrev = true;

            this.x = pos.x; this.y = pos.y; this.z = pos.z;
            this.dirX = dir.x; this.dirY = dir.y; this.dirZ = dir.z;

            float len = Math.min(length, (float) WAVE_LENGTH_CAP);
            // 宽度直接使用服务端传入值（有限穿透时长度缩短但宽度不降低）
            float hw = (float) Math.max(0, width);
            // 动态透明度：随长度增加透明度降低，长度达10格时降到最低（可看穿、不遮挡视线）
            float[] alphas = computeSpearAlphas(len);
            this.centerAlpha = alphas[0];
            this.colorAlpha = alphas[1];
            this.outerAlpha = alphas[2];
            this.bloomAlpha = alphas[3];
            this.len = len;
            this.width = hw;

            this.targetCenterHW = hw * 0.6f;
            this.targetCenterLen = len * 0.6f;
            this.targetColorHW = hw * 0.8f;
            this.targetColorLen = len * 0.8f;
            this.targetOuterHW = hw;
            this.targetOuterLen = len;
        }

        public boolean isExpired(long currentTime) {
            if (dynamic) {
                return false;
            }
            return currentTime - startTime >= durationTicks;
        }
    }
}
