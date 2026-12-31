package com.gytrinket.gytrinket.core.entity.construct.turret;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 炮台程序化开火后坐力与独立多枚随机抛壳物理动画工具（纯数学计算，不依赖客户端渲染上下文，便于回归测试）。
 */
public final class TurretAnimationPose {

    /** 单侧炮管完整后坐+回弹周期（tick，约 0.16 秒） */
    public static final float BARREL_RECOIL_DURATION_TICKS = 3.2F;
    /** 炮管最大后坐距离（模型像素） */
    public static final float BARREL_MAX_RECOIL_Z = 2.8F;
    /** 炮管到达后坐峰值的刻数 */
    public static final float BARREL_RECOIL_PEAK_TICKS = 0.65F;

    /** 炮台主体（turret_head）轻微后坐震感周期（tick） */
    public static final float HEAD_KICK_DURATION_TICKS = 1.8F;
    /** 炮台主体最大后坐位移（模型像素） */
    public static final float HEAD_MAX_KICK_Z = 0.55F;
    /** 炮台主体开火瞬时轻微抬头角（度） */
    public static final float HEAD_MAX_KICK_PITCH_DEG = 1.8F;
    /** 炮台主体左右交替开火时的轻微偏摆角（度） */
    public static final float HEAD_MAX_KICK_YAW_DEG = 0.85F;

    /** 独立抛洒弹壳队列上限（满攻速 2 发/tick × 16 tick = 32 枚，留足余量绝不覆盖未飞完的弹壳） */
    public static final int MAX_ACTIVE_SHELLS = 64;
    /** 弹壳默认飞行重力加速度（格/tick²，按炮台 scale 同步缩放） */
    public static final float SHELL_BASE_GRAVITY = 0.026F;

    private TurretAnimationPose() {}

    /**
     * 一枚独立飞行中的黄铜弹壳快照：在抛出瞬间固定发射位置、世界速度与翻滚角速度，
     * 即使炮台随后剧烈转动或高频连射，已抛出的弹壳也会完整走完自身抛物线而不会消失或甩动。
     */
    public record EjectedShell(
            float spawnTick,
            float lifeTicks,
            float ox, float oy, float oz,
            float vx, float vy, float vz,
            float gravity,
            float initRotX, float initRotY, float initRotZ,
            float spinX, float spinY, float spinZ,
            float baseScale
    ) {
        public boolean isExpired(float nowTick) {
            return (nowTick - spawnTick) >= lifeTicks;
        }
    }

    /**
     * 某时刻采样得到的弹壳世界相对偏移（相对炮台脚底）、三维翻滚角（弧度）与缩放。
     */
    public record SampledShell(
            boolean visible,
            float offsetX,
            float offsetY,
            float offsetZ,
            float rotX,
            float rotY,
            float rotZ,
            float scale
    ) {
        public static final SampledShell HIDDEN = new SampledShell(false, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * 计算单侧炮管沿 {@code +Z}（向后）的液压后坐偏移（模型像素）。
     */
    public static float computeBarrelRecoilZ(float ticksSinceShot) {
        if (ticksSinceShot < 0.0F || ticksSinceShot >= BARREL_RECOIL_DURATION_TICKS) {
            return 0.0F;
        }
        if (ticksSinceShot <= BARREL_RECOIL_PEAK_TICKS) {
            float t = ticksSinceShot / BARREL_RECOIL_PEAK_TICKS;
            return BARREL_MAX_RECOIL_Z * t;
        }
        float t = (ticksSinceShot - BARREL_RECOIL_PEAK_TICKS)
                / (BARREL_RECOIL_DURATION_TICKS - BARREL_RECOIL_PEAK_TICKS);
        float ease = 1.0F - t;
        return BARREL_MAX_RECOIL_Z * ease * ease;
    }

    /**
     * 计算炮台主体（turret_head）的轻微后坐位移因子（0..1）。
     */
    public static float computeHeadKickFactor(float ticksSinceShot) {
        if (ticksSinceShot < 0.0F || ticksSinceShot >= HEAD_KICK_DURATION_TICKS) {
            return 0.0F;
        }
        float remain = 1.0F - (ticksSinceShot / HEAD_KICK_DURATION_TICKS);
        return remain * remain;
    }

    /**
     * 生成一枚带随机方向、整体向炮台身后上方抛洒的独立黄铜弹壳。
     *
     * @param spawnTick    抛出时刻（客户端 tick）
     * @param yawDegrees   抛出瞬间炮台偏航角（度）
     * @param pitchDegrees 抛出瞬间炮台俯仰角（度）
     * @param sideSign     {@code -1.0} 实体左侧炮管，{@code +1.0} 实体右侧炮管
     * @param entityScale  炮台当前实体缩放倍率
     * @param r1           随机值 [0, 1)：控制向身后抛洒初速
     * @param r2           随机值 [0, 1)：控制向外侧散射初速
     * @param r3           随机值 [0, 1)：控制向上抛出初速与飞行时长
     * @param r4           随机值 [0, 1)：控制翻滚自转速度与方向扰动
     */
    public static EjectedShell createRandomizedBackwardShell(float spawnTick,
                                                             float yawDegrees,
                                                             float pitchDegrees,
                                                             double sideSign,
                                                             float entityScale,
                                                             float r1,
                                                             float r2,
                                                             float r3,
                                                             float r4) {
        float safeScale = Math.max(0.05F, entityScale);
        TurretAimMath.TurretBasis basis = TurretAimMath.computeTurretBasis(yawDegrees, pitchDegrees);
        Vec3 originOffset = TurretAimMath.computeShellEjectionOffset(yawDegrees, pitchDegrees, sideSign, safeScale);

        // 水平后向向量（无论炮台仰角多高，始终保证弹壳整体朝炮台「身后」抛出！）
        double yawRad = Math.toRadians(yawDegrees);
        Vec3 flatBackward = new Vec3(Math.sin(yawRad), 0.0D, -Math.cos(yawRad));
        // 结合 65% 水平身后 + 35% 炮管轴线后向，使仰射/俯射时抛壳方向既自然又整体朝身后
        Vec3 backwardDir = flatBackward.scale(0.65D).add(basis.forward().scale(-0.35D)).normalize();
        // 略微混合世界垂直向上与炮台局部上方，避免大仰角时弹壳砸向炮身
        Vec3 upwardDir = new Vec3(0.0D, 0.72D, 0.0D).add(basis.up().scale(0.28D)).normalize();

        // 随机初速度（整体向身后，外侧轻散，向上抛起）
        double backSpeed = (0.145D + r1 * 0.115D) * safeScale;                 // 主分量：明显向身后飞出
        double sideSpeed = ((0.050D + r2 * 0.085D) * sideSign + (r4 - 0.5D) * 0.045D) * safeScale;
        double upSpeed = (0.115D + r3 * 0.095D) * safeScale;

        Vec3 vel = backwardDir.scale(backSpeed)
                .add(basis.right().scale(sideSpeed))
                .add(upwardDir.scale(upSpeed));

        float lifeTicks = 11.5F + r3 * 4.5F; // 0.58 ~ 0.80 秒完整抛物线
        float gravity = SHELL_BASE_GRAVITY * safeScale;

        float initRotX = (r1 - 0.5F) * 0.6F;
        float initRotY = (float) Math.toRadians(180.0F - yawDegrees) + (r2 - 0.5F) * 0.5F;
        float initRotZ = (r4 - 0.5F) * 0.6F;

        float spinX = (0.42F + r1 * 0.45F) * (r4 > 0.5F ? 1.0F : -1.0F);
        float spinY = (float) (sideSign * (0.28F + r2 * 0.35F));
        float spinZ = (float) (-sideSign * (0.36F + r3 * 0.42F));

        return new EjectedShell(
                spawnTick, lifeTicks,
                (float) originOffset.x, (float) originOffset.y, (float) originOffset.z,
                (float) vel.x, (float) vel.y, (float) vel.z,
                gravity,
                initRotX, initRotY, initRotZ,
                spinX, spinY, spinZ,
                safeScale * (float) TurretAimMath.MODEL_RENDER_SCALE
        );
    }

    /**
     * 按当前客户端时间采样一枚独立弹壳的三维相对位置、翻滚旋转与淡出缩放。
     */
    public static SampledShell sampleShell(EjectedShell shell, float nowTick) {
        float age = nowTick - shell.spawnTick();
        if (age < 0.0F || age >= shell.lifeTicks()) {
            return SampledShell.HIDDEN;
        }
        float dx = shell.ox() + shell.vx() * age;
        float dy = shell.oy() + shell.vy() * age - 0.5F * shell.gravity() * age * age;
        float dz = shell.oz() + shell.vz() * age;

        float rx = shell.initRotX() + shell.spinX() * age;
        float ry = shell.initRotY() + shell.spinY() * age;
        float rz = shell.initRotZ() + shell.spinZ() * age;

        float u = age / shell.lifeTicks();
        float fade = u > 0.78F ? Mth.lerp((u - 0.78F) / 0.22F, 1.0F, 0.0F) : 1.0F;
        return new SampledShell(true, dx, dy, dz, rx, ry, rz, shell.baseScale() * fade);
    }
}
