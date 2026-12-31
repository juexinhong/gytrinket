package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.core.shield.ShieldRingLayout;
import net.minecraft.world.phys.Vec3;
import java.util.concurrent.ThreadLocalRandom;

public class ShieldParticleData {

    /** 常规粒子：受击 / 待机（按受击环跟随主体播放） */
    public static final int KIND_HIT = 0;
    /** 护盾破裂粒子：被这一下打碎的那圈受击粒子 */
    public static final int KIND_BREAK = 1;

    /** 常规粒子寿命（刻），1 秒 */
    public static final int HIT_LIFETIME = 20;

    public final int entityId;
    // 从实体脚底到球心的偏移
    public final double originOffsetX, originOffsetY, originOffsetZ;
    // 从球心到粒子位置的偏移
    public final double offsetX, offsetY, offsetZ;
    // 从粒子指向球心的方向（归一化）
    public final double dirX, dirY, dirZ;
    // 每颗粒子的随机种子：驱动自旋、尺寸抖动、切面闪烁相位
    public final float seedA, seedB;

    public int age = 0;
    public final int lifetime;

    /** 这一次受击的编号（同一批共用一个；0 = 不计入让位体系，比如待机粒子） */
    public final int burstId;

    /** 粒子种类：{@link #KIND_HIT} / {@link #KIND_BREAK} */
    public final int kind;

    /**
     * 破裂粒子的锚点（世界坐标，破裂发生的那一刻定死）。
     * <p>
     * 常规粒子永远跟着主体走；破裂的碎片则留在原地 —— 护盾碎了，
     * 那一圈被打飞的粒子就不该再跟着人平移。
     */
    public double anchorX, anchorY, anchorZ;
    public boolean anchored = false;

    /** 破裂的受击轴（球心 → 攻击者，归一化）：碎片沿它的反方向被击退 */
    public double axisX, axisY, axisZ;

    /** 破裂碎片的整体速度倍率（由种子推导，三套形象共用同一份） */
    public final float breakSpeed;
    /** 面内自旋角速度（弧度/刻，带方向） */
    public final float breakSpin;
    /** 整体翻滚角速度（弧度/刻，带方向）：让碎片翻面，而不是一张薄片原地转 */
    public final float breakTumble;
    /** 每颗粒子的随机散开方向（世界空间，未归一化的小偏移） */
    public final float scatterX, scatterY, scatterZ;
    /** 淡出相位的个体偏移（0..1），让碎片不是同时消失 */
    public final float breakPhase;

    /**
     * 让位状态。
     * <p>
     * 被标记后不会立刻消失：先把「出现动画」走完（{@link #yieldMarkAge} 之前如果还没出场完，
     * 就等到出场完），再在 2 刻内把透明度压到 0 —— 连续受击时才有波浪涌动感。
     */
    public boolean yielding = false;
    public int yieldMarkAge = 0;

    public ShieldParticleData(int entityId,
                             double originOffsetX, double originOffsetY, double originOffsetZ,
                             double offsetX, double offsetY, double offsetZ,
                             double dirX, double dirY, double dirZ) {
        this(entityId, originOffsetX, originOffsetY, originOffsetZ,
             offsetX, offsetY, offsetZ, dirX, dirY, dirZ,
             ThreadLocalRandom.current().nextFloat(),
             ThreadLocalRandom.current().nextFloat(), 0);
    }

    public ShieldParticleData(int entityId,
                             double originOffsetX, double originOffsetY, double originOffsetZ,
                             double offsetX, double offsetY, double offsetZ,
                             double dirX, double dirY, double dirZ,
                             float seedA, float seedB) {
        this(entityId, originOffsetX, originOffsetY, originOffsetZ,
             offsetX, offsetY, offsetZ, dirX, dirY, dirZ, seedA, seedB, 0);
    }

    public ShieldParticleData(int entityId,
                             double originOffsetX, double originOffsetY, double originOffsetZ,
                             double offsetX, double offsetY, double offsetZ,
                             double dirX, double dirY, double dirZ,
                             float seedA, float seedB, int burstId) {
        this(entityId, originOffsetX, originOffsetY, originOffsetZ,
             offsetX, offsetY, offsetZ, dirX, dirY, dirZ, seedA, seedB, burstId,
             KIND_HIT, 0);
    }

    /**
     * @param kind     粒子种类，决定寿命与整套动画
     * @param startAge 初始年龄（破裂碎片可以给负数表示"晚几刻再出场"）
     */
    public ShieldParticleData(int entityId,
                             double originOffsetX, double originOffsetY, double originOffsetZ,
                             double offsetX, double offsetY, double offsetZ,
                             double dirX, double dirY, double dirZ,
                             float seedA, float seedB, int burstId,
                             int kind, int startAge) {
        this(entityId, originOffsetX, originOffsetY, originOffsetZ, offsetX, offsetY, offsetZ,
                dirX, dirY, dirZ, seedA, seedB, burstId, kind, startAge, null);
    }

    final Vec3 cellRight;

    ShieldParticleData(int entityId,
                             double originOffsetX, double originOffsetY, double originOffsetZ,
                             double offsetX, double offsetY, double offsetZ,
                             double dirX, double dirY, double dirZ,
                             float seedA, float seedB, int burstId,
                             int kind, int startAge, Vec3 ringAxis) {
        Vec3 cell = new Vec3(offsetX, offsetY, offsetZ);
        this.cellRight = ShieldRingLayout.cellRight(ringAxis == null ? cell : ringAxis, cell);
        this.entityId = entityId;
        this.originOffsetX = originOffsetX;
        this.originOffsetY = originOffsetY;
        this.originOffsetZ = originOffsetZ;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
        this.dirX = dirX;
        this.dirY = dirY;
        this.dirZ = dirZ;
        this.seedA = seedA;
        this.seedB = seedB;
        this.burstId = burstId;
        this.kind = kind;
        this.age = startAge;
        this.lifetime = kind == KIND_BREAK ? ShieldBreakAnim.LIFETIME : HIT_LIFETIME;

        // 破裂碎片的个体差异全部由种子推导：同一颗在任意客户端 / 任意形象下表现一致
        this.breakSpeed = ShieldBreakAnim.SPEED_MIN + seedB * ShieldBreakAnim.SPEED_RANGE;
        this.breakSpin = (0.10F + seedA * 0.22F) * (seedB < 0.5F ? -1.0F : 1.0F);
        this.breakTumble = (0.16F + seedB * 0.20F) * (seedA < 0.5F ? -1.0F : 1.0F);
        this.breakPhase = seedA;
        // 散开方向：横向为主，纵向略微偏上（碎片被打飞起来才好看）
        this.scatterX = (seedA - 0.5F) * 2.0F;
        this.scatterY = (seedB - 0.5F) * 1.2F + 0.45F;
        this.scatterZ = (seedA * 1.7F - seedB * 0.7F - 0.5F) * 2.0F;
    }

    public boolean isBreak() {
        return kind == KIND_BREAK;
    }

    public void tick() {
        age++;
    }
}
