package com.gytrinket.gytrinket.client.effect.particle;

/**
 * 护盾破裂动画的时间轴（三套形象共用）。
 * <p>
 * 以「受击动画」为蓝本：受击是在冲击点弹出一圈六边形粒子、原地亮一下就散；
 * 破裂则是<b>同一圈粒子真的被这一下打飞了</b>：
 * <ol>
 *   <li><b>顿一下</b>（0 ~ {@link #HOLD_TICKS} 刻）：整圈先保持受击圈的形状亮一下 ——
 *       这是"护盾顶住了"的最后一瞬，也保证玩家看得出是从那圈受击粒子变过去的；</li>
 *   <li><b>被击退</b>：整圈沿受击轴的反方向后退，先快后慢；</li>
 *   <li><b>炸散</b>：同时沿冲击点的切向向四周扩散，每颗粒子还有自己的随机散开量，
 *       环被打碎成不规则的飞溅；</li>
 *   <li><b>翻滚</b>：除了面内自旋，还绕一条与自身法线垂直的轴整体翻滚，
 *       所以碎片会翻面 —— 是块状飞溅，不是一张薄片在原地转；</li>
 *   <li><b>渐隐</b>：位移、缩小、淡出三件事同时收尾，到寿命 0.80 附近彻底消失，
 *       不会有一堆碎片停在半空。</li>
 * </ol>
 * 白热（{@link #heat}）单独走一条更快的衰减曲线：只在前 0.35 秒左右发作，
 * 交给着色器做"碎掉的瞬间那一下高光"，之后回到正常水晶色。
 * <p>
 * 这里只算"应该怎么动"，不碰任何渲染 API；三套形象各自把结果套到自己的几何上，
 * 所以水晶 / 立体宝石 / 平面粒子的破裂是同一套节奏。
 */
final class ShieldBreakAnim {

    private ShieldBreakAnim() {
    }

    /** 破裂碎片寿命（刻）：比常规粒子（20）略长，但 0.80 处就淡没了 */
    static final int LIFETIME = 22;

    /** 开炸前保持受击圈形状的时长（刻） */
    static final float HOLD_TICKS = 1.5F;
    /** 位移主要发生在这一段（刻） */
    static final float MOTION_TICKS = 10.0F;
    /** 位移曲线总时长 = MOTION_TICKS × 这个系数（缓出，尾段仍在缓慢移动） */
    static final float MOTION_TAIL = 1.6F;

    /**
     * 飞溅速度倍率：位移曲线的时间轴不动（见 {@link #MOTION_TICKS}），
     * 直接把各方向的距离乘上去 —— 每刻走过的距离就是这么多倍，也就是"飞溅得更快"。
     * 旋转速度不跟着变（自旋 / 翻滚是独立的角速度），所以是飞得更猛、转得照旧。
     */
    static final float SPLASH_SPEED = 2.0F;

    /** 后退距离（格，沿受击轴反向） */
    static final float RECOIL = 0.48F * SPLASH_SPEED;
    /** 四周扩散距离（格，沿冲击点切向） */
    static final float SPREAD = 0.36F * SPLASH_SPEED;
    /** 每颗粒子自己的随机散开量（格） */
    static final float SCATTER = 0.34F * SPLASH_SPEED;
    /** 沿法线再往外推一点（格）：别一头扎进身体里 */
    static final float PUFF = 0.14F * SPLASH_SPEED;
    /** 下坠（格） */
    static final float DROOP = 0.14F;

    /** 破裂碎片和受击粒子差不多大，之后快速缩小 */
    static final float SIZE_BOOST = 1.02F;
    /** 外飞最大 / 最小速度倍率（个体差异） */
    static final float SPEED_MIN = 0.86F;
    static final float SPEED_RANGE = 0.30F;

    /** 碎片还没出场：整颗不画 */
    static boolean dormant(ShieldParticleData particle, float age) {
        return age < 0.0F;
    }

    /** 整体位移进度（0..1）：顿一下之后才动，缓出但尾段仍在缓慢移动 */
    static float motion(float age) {
        float t = clamp01((age - HOLD_TICKS) / (MOTION_TICKS * MOTION_TAIL));
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    /** 后退距离（格） */
    static float recoil(ShieldParticleData particle, float age) {
        return RECOIL * particle.breakSpeed * motion(age);
    }

    /** 切向扩散距离（格） */
    static float spread(ShieldParticleData particle, float age) {
        return SPREAD * particle.breakSpeed * motion(age);
    }

    /** 个体随机散开距离（格） */
    static float scatter(ShieldParticleData particle, float age) {
        return SCATTER * particle.breakSpeed * motion(age);
    }

    /** 沿法线外推距离（格） */
    static float puff(ShieldParticleData particle, float age) {
        return PUFF * particle.breakSpeed * motion(age);
    }

    /** 下坠深度（格） */
    static float droop(ShieldParticleData particle, float age) {
        float t = clamp01((age - HOLD_TICKS) / MOTION_TICKS);
        return DROOP * particle.breakSpeed * t * t;
    }

    /**
     * 尺寸倍率：先保持受击圈的尺寸，被打飞后一路缩到 0.34 收尾 ——
     * 配合淡出，碎片不会停在半空做定格。
     */
    static float sizeMul(ShieldParticleData particle, float age) {
        float lifeT = clamp01(age / LIFETIME);
        float shrink = 1.0F - 0.66F * smoothstep(clamp01((lifeT - 0.10F) / 0.62F));
        return shrink * SIZE_BOOST;
    }

    /**
     * 透明度：先按受击圈的样子亮起来；开炸之后按个体相位先后淡出，
     * 到寿命 0.78 彻底归零（不会有一堆碎片停在原地）。
     */
    static float alpha(ShieldParticleData particle, float age) {
        if (age < 0.0F) {
            return 0.0F;
        }
        float appear = smoothstep(clamp01(age / 1.2F));
        float lifeT = clamp01(age / LIFETIME);
        float outStart = 0.20F + 0.12F * particle.breakPhase;
        float fade = 1.0F - smoothstep(clamp01((lifeT - outStart) / 0.42F));
        // 再压一道保险：0.78 之后一定没有
        fade *= 1.0F - smoothstep(clamp01((lifeT - 0.80F) / 0.20F));
        return appear * fade * 0.98F;
    }

    /** 白热程度（0..1）：碎掉的那一瞬间整圈发白，0.35 秒内退干净 */
    static float heat(ShieldParticleData particle, float age) {
        if (age < 0.0F) {
            return 0.0F;
        }
        float t = clamp01((age - HOLD_TICKS) / 6.5F);
        float k = 1.0F - t;
        return k * k;
    }

    /** 面内自旋角（弧度）：绕自身法线转（顿住那两刻不转，先保持受击圈的姿态） */
    static float spin(ShieldParticleData particle, float age) {
        return particle.breakSpin * Math.max(0.0F, age - HOLD_TICKS);
    }

    /** 整体翻滚角（弧度）：绕一条与法线垂直的轴翻面，配合自旋才是立体翻滚 */
    static float tumble(ShieldParticleData particle, float age) {
        return particle.breakTumble * Math.max(0.0F, age - HOLD_TICKS);
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : (v > 1.0F ? 1.0F : v);
    }

    private static float smoothstep(float t) {
        return t * t * (3.0F - 2.0F * t);
    }
}
