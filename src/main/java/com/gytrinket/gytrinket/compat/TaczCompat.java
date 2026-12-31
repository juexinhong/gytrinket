package com.gytrinket.gytrinket.compat;

import com.gytrinket.gytrinket.core.attack_mode.burst_fire.ProjectileBurstManager;
import com.gytrinket.gytrinket.core.projectile.ProjectileSnapshot;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * TACZ（永恒枪械工坊：零）1.19.2 可选联动。
 * <p>
 * 与 1.20.1 分支的 {@code TaczCompat} 语义一致：
 * <ul>
 *   <li>弹射物点射冷却期间取消 TACZ 的 {@code GunShootEvent} / {@code GunFireEvent}，
 *       避免冷却期内继续开枪绕过点射节奏；</li>
 *   <li>读取枪械数据实际射击间隔（RPM/配件/热量修正）作为点射攻击冷却的攻速基准；</li>
 *   <li>反射护盾的 TACZ 动能子弹克隆（{@link #copyBullet} / {@link #resetBulletOrigin}）：
 *       TACZ 子弹是 {@code noSave} 弹射物，伤害/弹药/枪械等弹道参数只在内存字段里，
 *       按普通弹射物「按类型新建」会得到一颗空子弹。</li>
 * </ul>
 * <p>
 * 基础射速与反射联动保留运行时 API 查询，兼容 1.19.2 的 TaCZ 补丁版本。
 */
public final class TaczCompat {

    public static final String TACZ_MODID = "tacz";

    private static volatile boolean initialized;
    private static volatile boolean available;
    private static volatile boolean warned;

    private static Method getIGunOrNull;
    private static Method getGunId;
    private static Method getFireMode;
    private static Method getCommonGunIndex;
    private static Method getGunData;
    private static Method getShootInterval;

    private TaczCompat() {
    }

    /** 在 compat 模块注册阶段调用；TACZ 未安装时静默失效。 */
    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        if (!ModList.get().isLoaded(TACZ_MODID)) {
            return;
        }
        try {
            Class<?> iGunClass = Class.forName("com.tacz.guns.api.item.IGun");
            Class<?> timelessApi = Class.forName("com.tacz.guns.api.TimelessAPI");
            Class<?> commonGunIndex = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
            Class<?> gunData = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");
            Class<?> fireMode = Class.forName("com.tacz.guns.api.item.gun.FireMode");

            getIGunOrNull = iGunClass.getMethod("getIGunOrNull", ItemStack.class);
            getGunId = iGunClass.getMethod("getGunId", ItemStack.class);
            getFireMode = iGunClass.getMethod("getFireMode", ItemStack.class);
            getCommonGunIndex = timelessApi.getMethod("getCommonGunIndex", ResourceLocation.class);
            getGunData = commonGunIndex.getMethod("getGunData");
            getShootInterval = gunData.getMethod("getShootInterval", LivingEntity.class, fireMode);

            registerCancelable(Class.forName("com.tacz.guns.api.event.common.GunShootEvent"));
            registerCancelable(Class.forName("com.tacz.guns.api.event.common.GunFireEvent"));
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, net.minecraftforge.event.entity.EntityJoinLevelEvent.class, TaczCombat.Guns::onBulletSpawn);
            available = true;
            gytrinket.LOGGER.info("[tacz] 1.19.2 联动已启用");
        } catch (Throwable throwable) {
            available = false;
            gytrinket.LOGGER.warn("[tacz] 1.19.2 联动初始化失败，已降级为无联动", throwable);
        }
    }

    public static boolean isTaczLoaded() {
        return ModList.get().isLoaded(TACZ_MODID);
    }

    /**
     * 读取 TACZ 枪械数据实际射击间隔换算的射速（发/秒）；非 TACZ 枪或联动不可用时返回 null。
     * 反射缓存命中后每次调用只有几次 Method.invoke，不进入 tick 循环。
     */
    public static Double getGunFireRate(LivingEntity shooter, ItemStack gunItemStack) {
        if (!available) {
            return null;
        }
        try {
            Object iGun = getIGunOrNull.invoke(null, gunItemStack);
            if (iGun == null) {
                return null;
            }
            ResourceLocation gunId = (ResourceLocation) getGunId.invoke(iGun, gunItemStack);
            if (gunId == null) {
                return null;
            }
            Optional<?> index = (Optional<?>) getCommonGunIndex.invoke(null, gunId);
            if (index == null || index.isEmpty()) {
                return null;
            }
            Object data = getGunData.invoke(index.get());
            if (data == null) {
                return null;
            }
            Object mode = getFireMode.invoke(iGun, gunItemStack);
            long intervalMs = (long) getShootInterval.invoke(data, shooter, mode);
            return intervalMs > 0L ? 1000.0D / intervalMs : null;
        } catch (Throwable throwable) {
            warnOnce("读取 TACZ 枪械射速失败", throwable);
            return null;
        }
    }

    // ==================================================================
    // 反射护盾：TACZ 动能子弹克隆（1.19.2 反射模式）
    // ==================================================================

    /** TACZ 动能子弹类名（1.19.2 与 1.20.1 同名） */
    private static final String TACZ_BULLET_CLASS = "com.tacz.guns.entity.EntityKineticBullet";

    /** TACZ 子弹距离伤害衰减的起始位置字段（无公开 setter，只能反射回写） */
    private static volatile Field bulletStartPosField;
    /** 字段解析只做一次（含解析失败的结果），避免每次反弹都查反射 */
    private static volatile boolean bulletStartPosResolved;

    /**
     * 是否为 TACZ 动能子弹（{@code com.tacz.guns.entity.EntityKineticBullet}）。
     * <p>
     * 按类名沿继承链匹配；
     * TACZ 未安装时直接返回 false。
     */
    public static boolean isTaczBullet(Entity entity) {
        if (entity == null || !isTaczLoaded()) {
            return false;
        }
        for (Class<?> clazz = entity.getClass(); clazz != null; clazz = clazz.getSuperclass()) {
            if (TACZ_BULLET_CLASS.equals(clazz.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 克隆一颗 TACZ 动能子弹（反射护盾反弹用）。
     * <p>
     * 不能像原版弹射物那样 {@code projectile.getType().create(level)}：
     * TACZ 子弹的实体类型声明 {@code noSave}，伤害序列、弹药/枪械 ID、爆炸/点燃/穿透
     * 等全部弹道参数都只存在于实例字段，按类型新建得到的是空子弹——伤害为 0，
     * 且 {@code writeSpawnData} 写出 null 的枪械 ID 时直接 NPE。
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
            warnOnce("反射护盾克隆 TACZ 子弹失败（本次不反弹）", throwable);
            return null;
        }
    }

    /**
     * 重设 TACZ 子弹的距离伤害衰减起点为当前位置（反射护盾专用）。
     * <p>
     * TACZ 的 {@code EntityKineticBullet#getDamage} 按命中点与 {@code startPos}（枪口位置）
     * 的距离查距离伤害表：克隆体若沿用原始枪口位置，反弹弹在近距离命中时也可能因
     * 「离枪口太远」被衰减到 0 伤害。反射护盾的语义是从护盾处重新射出，因此把起点改成
     * 反弹生成位置，让反弹弹在近距离按满伤害结算、随返程距离正常衰减。
     * <p>
     * 反射失败（字段名变化等）时静默跳过：只影响衰减基准，不影响其余弹道参数。
     */
    public static void resetBulletOrigin(Projectile projectile) {
        if (!isTaczBullet(projectile)) {
            return;
        }
        try {
            Field field = resolveBulletStartPosField(projectile.getClass());
            if (field != null) {
                field.set(projectile, projectile.position());
            }
        } catch (Throwable ignored) {
            // 反射失败只影响距离衰减基准，不阻断反弹
        }
    }

    @Nullable
    private static Field resolveBulletStartPosField(Class<?> bulletClass) {
        if (!bulletStartPosResolved) {
            bulletStartPosResolved = true;
            for (Class<?> clazz = bulletClass; clazz != null; clazz = clazz.getSuperclass()) {
                try {
                    Field field = clazz.getDeclaredField("startPos");
                    field.setAccessible(true);
                    bulletStartPosField = field;
                    break;
                } catch (NoSuchFieldException ignored) {
                    // 继续向父类找
                }
            }
        }
        return bulletStartPosField;
    }

    private static void registerCancelable(Class<?> eventClass) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false,
                (Class) eventClass, (Consumer) event -> handleGunEvent(eventClass, event));
    }
    private static void handleGunEvent(Class<?> eventClass, Object event) {
        if (!(event instanceof Event forgeEvent)) {
            return;
        }
        try {
            LivingEntity shooter = (LivingEntity) eventClass.getMethod("getShooter").invoke(event);
            ItemStack stack = (ItemStack) eventClass.getMethod("getGunItemStack").invoke(event);
            if (shouldBlockGunAction(shooter, stack)) {
                forgeEvent.setCanceled(true);
            } else if (eventClass.getSimpleName().equals("GunFireEvent")) {
                TaczCombat.Guns.beginShot(shooter, stack);
            }
        } catch (Throwable throwable) {
            warnOnce("处理 TACZ 射击事件失败", throwable);
        }
    }

    private static boolean shouldBlockGunAction(LivingEntity shooter, ItemStack gunItemStack) {
        if (!(shooter instanceof Player player)) {
            return false;
        }
        if (player.getLevel().isClientSide) {
            return player.getCooldowns().isOnCooldown(gunItemStack.getItem());
        }
        return shooter instanceof ServerPlayer
                && ProjectileBurstManager.isInProjectileBurstCooldown(player);
    }

    private static void warnOnce(String message, Throwable throwable) {
        if (!warned) {
            warned = true;
            gytrinket.LOGGER.warn("[tacz] {}（后续同类错误不再刷屏）", message, throwable);
        }
    }
}
