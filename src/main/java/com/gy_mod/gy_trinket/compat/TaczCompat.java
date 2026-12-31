package com.gy_mod.gy_trinket.compat;

import com.gy_mod.gy_trinket.core.attack_mode.burst_fire.ProjectileBurstManager;
import com.gy_mod.gy_trinket.core.projectile.ProjectileSnapshot;
import com.gy_mod.gy_trinket.gytrinket;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * TACZ 永恒枪械（Zero，1.20.1 独占）可选联动：
 * <ul>
 * <li>弹射物点射冷却期间禁用枪械射击（事件拦截）</li>
 * <li>读取枪械数据设置的射速，作为弹射物点射攻击冷却的攻速修正值
 *     （{@link #getGunFireRate}，枪械的射击节奏由 TACZ 枪械数据决定，
 *     原版攻速属性对其无意义）</li>
 * <li>反射护盾的子弹克隆（{@link #copyBullet} / {@link #resetBulletOrigin}）：
 *     TACZ 动能子弹是 {@code noSave} 弹射物，伤害/弹药/枪械等弹道参数只在内存字段里，
 *     按普通弹射物「按类型新建」会得到一颗空子弹（详见方法注释）</li>
 * </ul>
 * <p>
 * 背景：点射触发的攻击冷却挂在原版物品冷却上（枪械物品转圈），但 TACZ 枪械射击
 * 走自己的网络包与射击时间戳冷却，不检查原版物品冷却，导致点射冷却期间玩家
 * 仍可继续开枪（新弹射物加入世界会再次触发点射，绕过攻击冷却节奏）。
 * <p>
 * 拦截的 TACZ 射击事件（均可取消）：
 * <ul>
 * <li>{@link GunShootEvent}：扣动扳机的射击入口事件。服务端取消 → 不广播射击、
 *     不进入枪械射击逻辑；客户端取消 → 不发送射击包、不做本地射击预测
 *     （无幽灵音效/动画）。</li>
 * <li>{@link GunFireEvent}：每次击发事件（Burst 模式一次扳机多次触发），
 *     覆盖逻辑机脚本枪等绕过 GunShootEvent 直接调用射击 API 的路径。
 *     服务端取消 → 不击发、不消耗弹药；客户端取消 → 不播放击发动画与音效。</li>
 * </ul>
 * <p>
 * 判定条件：
 * <ul>
 * <li>服务端（权威拦截）：射手处于弹射物点射冷却中
 *     （{@link ProjectileBurstManager#isInProjectileBurstCooldown}，
 *     冷却 = 连击段数 × 攻击间隔，高攻速下可短于复制循环时长、提前解禁，
 *     不限定具体枪械——点射冷却期内换枪同样禁用）。</li>
 * <li>客户端（表现抑制）：射击枪械处于原版物品冷却中（服务端挂冷却时自动同步
 *     到客户端，用于抑制本地射击预测表现；服务端始终兜底拦截）。</li>
 * </ul>
 * <p>
 * 安全降级：本类由 {@link #init()} 在 TACZ 已加载时手动注册事件监听（不用
 * EventBusSubscriber 注解扫描），玩家未安装 TACZ 时本类不会被加载，联动完全静默失效。
 */
public class TaczCompat {

    public static final String TACZ_MODID = "tacz";

    private TaczCompat() {
    }

    /**
     * 初始化：仅在 TACZ 已加载时注册枪械射击拦截监听。
     * 需在 mod 主类构造阶段调用。
     */
    public static void init() {
        if (isTaczLoaded()) {
            MinecraftForge.EVENT_BUS.register(TaczCompat.class);
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, net.minecraftforge.event.entity.EntityJoinLevelEvent.class, TaczCombat.Guns::onBulletSpawn);
        }
    }

    /**
     * 判断 TACZ 永恒枪械模组是否已加载。
     */
    public static boolean isTaczLoaded() {
        return ModList.get().isLoaded(TACZ_MODID);
    }

    /**
     * 扣动扳机的射击入口事件：点射冷却期间取消射击
     */
    @SubscribeEvent
    public static void onGunShoot(GunShootEvent event) {
        if (shouldBlockGunAction(event.getShooter(), event.getGunItemStack())) {
            event.setCanceled(true);
        }
    }

    /**
     * 每次击发事件：点射冷却期间取消击发（覆盖逻辑机脚本枪等直接调用射击 API 的路径）
     */
    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (shouldBlockGunAction(event.getShooter(), event.getGunItemStack())) {
            event.setCanceled(true);
        } else {
            TaczCombat.Guns.beginShot(event.getShooter(), event.getGunItemStack());
        }
    }

    /**
     * 判断是否应拦截本次枪械动作：
     * 服务端（权威拦截）：射手处于弹射物点射冷却中（冷却 = 连击段数 × 攻击间隔，
     * 高攻速下可短于复制循环时长，不限定具体枪械）；
     * 客户端（表现抑制）：射击枪械处于原版物品冷却中（服务端挂冷却自动同步到客户端），
     * 用于抑制本地射击预测表现；服务端始终兜底拦截
     */
    private static boolean shouldBlockGunAction(LivingEntity shooter, ItemStack gunItemStack) {
        if (!(shooter instanceof Player player)) {
            return false;
        }

        if (player.level().isClientSide()) {
            return player.getCooldowns().isOnCooldown(gunItemStack.getItem());
        }

        return shooter instanceof ServerPlayer
            && ProjectileBurstManager.isInProjectileBurstCooldown(player);
    }

    /**
     * 读取 TACZ 枪械数据设置的射速（发/秒），作为弹射物点射攻击冷却的攻速修正值。
     * <p>
     * 射速取枪械实际开火间隔（{@code 60000 / RPM}，含配件 RPM 修正与枪管热量减射修正），
     * 与枪械实际射击节奏一致。非 TACZ 枪或 TACZ 未加载时返回 null，调用方回退默认攻速逻辑。
     * <p>
     * 版本兼容：{@code GunData#getShootInterval} 在 TACZ 1.1.8 起改为三参重载
     * （多一个枪械物品栈参数，用于枪管热量与配件射速修正），1.1.4 及更早版本只有
     * {@code (LivingEntity, FireMode)} 两参重载。编译期直接绑定某一版本时，另一版本会抛
     * {@link NoSuchMethodError}；而本方法是在弹射物 {@code EntityJoinLevelEvent} 里被调用的，
     * 异常会被 Forge 事件总线原样上抛，直接导致弹射物无法加入世界（枪械「没有子弹」）。
     * 因此这里按运行时实际存在的重载反射调用，并把任何读取失败都降级为 null。
     * <p>
     * 类加载安全：TACZ 类型仅出现在内部方法中，TACZ 未加载时本方法提前返回不会被调用
     */
    public static Double getGunFireRate(LivingEntity shooter, ItemStack gunItemStack) {
        if (!isTaczLoaded()) {
            return null;
        }
        try {
            return getGunFireRateInternal(shooter, gunItemStack);
        } catch (Throwable throwable) {
            // 兜底：任何 TACZ API/反射异常都不能抛回事件总线（否则会吞掉弹射物生成）
            logGunFireRateError(throwable);
            return null;
        }
    }

    /** {@code GunData#getShootInterval} 的运行时重载（1.1.8+ 三参 / 1.1.4 及更早两参），只解析一次 */
    private static Method shootIntervalMethod;
    private static boolean shootIntervalMethodResolved;
    /** 射速读取异常只完整记录一次，避免每发子弹刷屏 */
    private static boolean gunFireRateErrorLogged;

    /**
     * 读取枪械实际射速（发/秒）：开火间隔 ms 换算
     */
    private static Double getGunFireRateInternal(LivingEntity shooter, ItemStack gunItemStack) {
        IGun iGun = IGun.getIGunOrNull(gunItemStack);
        if (iGun == null) {
            return null;
        }

        ResourceLocation gunId = iGun.getGunId(gunItemStack);
        if (gunId == null) {
            return null;
        }

        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> getShootIntervalMs(index.getGunData(), shooter, iGun.getFireMode(gunItemStack), gunItemStack))
                .filter(intervalMs -> intervalMs > 0)
                .map(intervalMs -> 1000.0 / intervalMs)
                .orElse(null);
    }

    /**
     * 取枪械开火间隔（ms），按 TACZ 运行时版本选择重载：
     * 1.1.8+ 用三参（含热量/配件射速修正），1.1.4 及更早用两参。
     * 两个重载都不存在时按 {@code 60000 / RPM} 兜底换算（RPM 接口两版一致）。
     *
     * @return 开火间隔毫秒；无法读取时返回 -1（调用方回退默认攻速）
     */
    private static long getShootIntervalMs(GunData gunData, LivingEntity shooter, FireMode fireMode, ItemStack gunItemStack) {
        Method method = resolveShootIntervalMethod();
        if (method != null) {
            try {
                Object interval = method.getParameterCount() == 3
                        ? method.invoke(gunData, shooter, fireMode, gunItemStack)
                        : method.invoke(gunData, shooter, fireMode);
                if (interval instanceof Number number && number.longValue() > 0) {
                    return number.longValue();
                }
            } catch (Throwable ignored) {
                // 反射调用失败：继续走 RPM 兜底
            }
        }
        try {
            int rpm = gunData.getRoundsPerMinute(fireMode);
            return rpm > 0 ? 60000L / rpm : -1L;
        } catch (Throwable throwable) {
            logGunFireRateError(throwable);
            return -1L;
        }
    }

    @Nullable
    private static Method resolveShootIntervalMethod() {
        if (!shootIntervalMethodResolved) {
            synchronized (TaczCompat.class) {
                if (!shootIntervalMethodResolved) {
                    shootIntervalMethod = findShootIntervalMethod();
                    shootIntervalMethodResolved = true;
                    if (shootIntervalMethod == null) {
                        gytrinket.LOGGER.warn("[tacz] 未找到 GunData#getShootInterval，枪械射速改按 RPM 换算");
                    } else if (shootIntervalMethod.getParameterCount() == 2) {
                        gytrinket.LOGGER.info("[tacz] 兼容 TACZ 1.1.4 及更早版本：GunData#getShootInterval(LivingEntity, FireMode)");
                    }
                }
            }
        }
        return shootIntervalMethod;
    }

    @Nullable
    private static Method findShootIntervalMethod() {
        try {
            return GunData.class.getMethod("getShootInterval", LivingEntity.class, FireMode.class, ItemStack.class);
        } catch (NoSuchMethodException ignored) {
            try {
                return GunData.class.getMethod("getShootInterval", LivingEntity.class, FireMode.class);
            } catch (NoSuchMethodException ignoredToo) {
                return null;
            }
        }
    }

    private static void logGunFireRateError(Throwable throwable) {
        if (!gunFireRateErrorLogged) {
            gunFireRateErrorLogged = true;
            gytrinket.LOGGER.warn("[tacz] 读取枪械射速失败，点射冷却回退默认攻速（不影响枪械射击）", throwable);
        }
    }

    // ==================================================================
    // 反射护盾：TACZ 动能子弹克隆
    // ==================================================================

    /** TACZ 子弹距离伤害衰减的起始位置字段（无公开 setter，只能反射回写） */
    private static Field bulletStartPosField;
    /** 字段解析只做一次（含解析失败的结果），避免每次反弹都查反射 */
    private static boolean bulletStartPosResolved;

    /**
     * 是否为 TACZ 动能子弹（{@code com.tacz.guns.entity.EntityKineticBullet}）。
     * <p>
     * TACZ 未加载时由 {@link #isTaczLoaded()} 短路直接返回 false，不会解析 TACZ 类型；
     * 本方法可安全地在通用护盾/反射逻辑中调用。
     */
    public static boolean isTaczBullet(Entity entity) {
        return isTaczLoaded() && entity instanceof EntityKineticBullet;
    }

    /**
     * 克隆一颗 TACZ 动能子弹（反射护盾反弹用）。
     * <p>
     * 不能像原版弹射物那样 {@code projectile.getType().create(level)}：
     * {@link EntityKineticBullet} 的实体类型声明 {@code noSave}，伤害序列、弹药/枪械 ID、
     * 爆炸/点燃/穿透等全部弹道参数都只存在于实例字段，按类型新建得到的是空子弹——
     * 伤害为 0，且 {@code writeSpawnData} 写出 null 的枪械 ID 时直接 NPE。
     * 因此这里改用 {@link ProjectileSnapshot}：NBT 还原原版骨架 + 反射回填全部自定义字段，
     * 克隆体与原始子弹的伤害/弹道完全一致（距离衰减基准随后由
     * {@link #resetBulletOrigin} 重设）。
     *
     * @param original 原始子弹（需仍在世界中、字段可读）
     * @param level    克隆体加入的世界
     * @return 克隆出的子弹；原实体不是 TACZ 子弹或克隆失败时返回 null（调用方放弃反弹，
     *         不要退化成按类型新建，否则会生成空子弹）
     */
    @Nullable
    public static Projectile copyBullet(Projectile original, Level level) {
        if (!isTaczBullet(original)) {
            return null;
        }
        try {
            Entity copy = ProjectileSnapshot.capture(original).restore(level);
            return copy instanceof Projectile projectile ? projectile : null;
        } catch (Throwable throwable) {
            gytrinket.LOGGER.warn("[tacz] 反射护盾克隆子弹失败（本次不反弹）", throwable);
            return null;
        }
    }

    /**
     * 重设 TACZ 子弹的距离伤害衰减起点为当前位置（反射护盾专用）。
     * <p>
     * {@code EntityKineticBullet#getDamage} 按命中点与 {@code startPos}（枪口位置）的距离
     * 查距离伤害表：克隆体若沿用原始枪口位置，反弹弹在近距离命中时也可能因「离枪口太远」
     * 被衰减到 0 伤害。反射护盾的语义是从护盾处重新射出，因此把起点改成反弹生成位置，
     * 让反弹弹在近距离按满伤害结算、随返程距离正常衰减。
     * <p>
     * 反射失败（字段名变化等）时静默跳过：只影响衰减基准，不影响其余弹道参数。
     */
    public static void resetBulletOrigin(Projectile projectile) {
        if (!isTaczBullet(projectile)) {
            return;
        }
        try {
            Field field = resolveBulletStartPosField();
            if (field != null) {
                field.set(projectile, projectile.position());
            }
        } catch (Throwable ignored) {
            // 反射失败只影响距离衰减基准，不阻断反弹
        }
    }

    @Nullable
    private static Field resolveBulletStartPosField() {
        if (!bulletStartPosResolved) {
            bulletStartPosResolved = true;
            try {
                Field field = EntityKineticBullet.class.getDeclaredField("startPos");
                field.setAccessible(true);
                bulletStartPosField = field;
            } catch (Throwable ignored) {
                // TACZ 版本变化导致字段不存在：保持 null，resetBulletOrigin 静默跳过
            }
        }
        return bulletStartPosField;
    }
}
