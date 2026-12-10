package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;

/**
 * 炮台实例参数（实例化机制：每个来源物品一个实例，各用各的物品级参数）
 * <p>
 * 数值仿照新星漂移（Nova Drift）炮台：
 * <ul>
 *   <li>基础生命：150 / 5 = 30.0</li>
 *   <li>基础伤害：35 / 100 = 0.35</li>
 *   <li>基础射速：6.5 次/秒（攻击间隔 ≈ 0.1538 秒）</li>
 *   <li>持续流失：5 / 5 = 1.0 点/秒（自然存在 30 秒）</li>
 *   <li>构建时间：30 秒 = 600 tick</li>
 *   <li>构造体上限：1</li>
 * </ul>
 */
public final class TurretInstanceParams {
    /** 炮台构建模块机制集合（实例来源物品声明此集合） */
    public static final String MECHANIC_SET = "turret_module_items";

    // ===== 物品级参数键 =====
    /** 构建时间（tick） */
    public static final String KEY_BUILD_TIME = "build_time";
    /** 基础生命值 */
    public static final String KEY_BASE_HEALTH = "base_health";
    /** 基础单发伤害 */
    public static final String KEY_BASE_DAMAGE = "base_damage";
    /** 基础数量上限（属性修正在此之上叠加） */
    public static final String KEY_BASE_COUNT = "base_count";
    /** 基础攻击间隔（秒），对应 6.5 发/秒 */
    public static final String KEY_ATTACK_INTERVAL = "attack_interval";
    /** 基础索敌/射程（格） */
    public static final String KEY_ATTACK_RANGE = "attack_range";
    /** 持续生命流失（点/秒） */
    public static final String KEY_DEGEN_PER_SECOND = "degen_per_second";
    /** 单轮连发次数（打满后进入停火装填期） */
    public static final String KEY_SHOTS_PER_BURST = "shots_per_burst";
    /** 基础停火装填时长（秒，受攻速影响缩短） */
    public static final String KEY_RELOAD_DURATION_SECONDS = "reload_duration_seconds";

    public static final double DEFAULT_BUILD_TIME = 600.0D;
    public static final double DEFAULT_BASE_HEALTH = 30.0D;
    public static final double DEFAULT_BASE_DAMAGE = 0.35D;
    public static final double DEFAULT_BASE_COUNT = 1.0D;
    public static final double DEFAULT_ATTACK_INTERVAL = 1.0D / 6.5D;
    public static final double DEFAULT_ATTACK_RANGE = 40.0D;
    public static final double DEFAULT_DEGEN_PER_SECOND = 1.0D;
    public static final double DEFAULT_SHOTS_PER_BURST = TurretAimMath.DEFAULT_SHOTS_PER_BURST;
    public static final double DEFAULT_RELOAD_DURATION_SECONDS = TurretAimMath.DEFAULT_RELOAD_DURATION_SECONDS;

    private TurretInstanceParams() {}

    public static double resolve(@Nullable MinecraftServer server, String itemId, String paramKey) {
        double fallback = fallbackFor(paramKey);
        return DefsQueries.resolveMechanicValueForItem(server, itemId, MECHANIC_SET, paramKey, fallback);
    }

    public static double resolveClient(net.minecraft.core.RegistryAccess access, String itemId, String paramKey) {
        double fallback = fallbackFor(paramKey);
        return com.gytrinket.gytrinket.core.defs.DefsClientView.clientResolveMechanicValueForItem(itemId, MECHANIC_SET, paramKey, fallback);
    }

    private static double fallbackFor(String paramKey) {
        return switch (paramKey) {
            case KEY_BUILD_TIME -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_BUILD_TIME, DEFAULT_BUILD_TIME);
            case KEY_BASE_HEALTH -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_BASE_HEALTH, DEFAULT_BASE_HEALTH);
            case KEY_BASE_DAMAGE -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_BASE_DAMAGE, DEFAULT_BASE_DAMAGE);
            case KEY_BASE_COUNT -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_BASE_COUNT, DEFAULT_BASE_COUNT);
            case KEY_ATTACK_INTERVAL -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_ATTACK_INTERVAL, DEFAULT_ATTACK_INTERVAL);
            case KEY_ATTACK_RANGE -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_ATTACK_RANGE, DEFAULT_ATTACK_RANGE);
            case KEY_DEGEN_PER_SECOND -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_DEGEN_PER_SECOND, DEFAULT_DEGEN_PER_SECOND);
            case KEY_SHOTS_PER_BURST -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_SHOTS_PER_BURST, DEFAULT_SHOTS_PER_BURST);
            case KEY_RELOAD_DURATION_SECONDS -> MechanicValueDefs.defaultValueOf(MECHANIC_SET, KEY_RELOAD_DURATION_SECONDS, DEFAULT_RELOAD_DURATION_SECONDS);
            default -> 0.0D;
        };
    }

    public static int getBuildTime(@Nullable MinecraftServer server, String itemId) {
        return Math.max(1, (int) Math.round(resolve(server, itemId, KEY_BUILD_TIME)));
    }

    public static int getBaseCount(@Nullable MinecraftServer server, String itemId) {
        return Math.max(0, (int) resolve(server, itemId, KEY_BASE_COUNT));
    }
}
