package com.gytrinket.gytrinket.core.entity.construct.wingman;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructAttributeApplier;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache.WingmanScan;
import com.gytrinket.gytrinket.core.entity.construct.ConstructType;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidConfig;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.BoidHelper;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.InterceptorAttackModeManager;
import com.gytrinket.gytrinket.core.entity.construct.wingman.attack_mode.InterceptorWeaponMode;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.core.modifier.ModifierHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;

/**
 * 僚机构造体实体类
 * <p>
 * 高阶其他构造体，行为接近无人机追击阵列。
 * 攻击时发射多枚爆破弹，爆破弹命中造成伤害并在销毁时产生模拟爆炸。
 * 无阵列系统，常驻无物理效果。
 */
public class WingmanConstructEntity extends AbstractConstructEntity {

    private WingmanConstruct wingmanConstruct;

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @javax.annotation.Nullable
    private String instanceKey;

    // ===== 追击行为参数 =====
    /** 索敌范围 */
    private static final float SEARCH_RANGE = 20.0f;
    /** 基础移动速度（无人机1.5倍） */
    private static final float MOVE_SPEED = 0.45f; // 无人机0.3 * 1.5
    /** 远离速度 */
    private static final float LEAVE_SPEED = 0.2f; // 无人机0.2
    /** 高度调整速度 */
    private static final float HEIGHT_ADJUST_SPEED = 0.2f; // 无人机0.2
    /** 待机跟随高度 */
    private static final float STANDBY_HEIGHT = 4.0f;
    /** 待机跟随触发距离 */
    private static final float STANDBY_RANGE = 7.0f;

    // Boid参数（僚机较松散）
    private static final BoidConfig BOID_CONFIG = new BoidConfig(
            2.0,  // comfortRange
            3.0,  // separationRange
            0.06, // separationStrength
            8.0,  // cohesionRange
            0.015,// cohesionStrength
            5.0,  // alignmentRange
            0.02  // alignmentStrength
    );
    private static final double VELOCITY_DAMPING = 0.8;

    /** 发射点位横向间距 */
    private static final float LAUNCH_SPACING = 0.07F;

    /** 每层额外后移距离 */
    private static final float TIER_BACK_OFFSET = 0.2F;

    // ===== 客户端同步数据 =====
    static final EntityDataAccessor<Boolean> DATA_INTERCEPTOR_MODE =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<ItemStack> DATA_INTERCEPTOR_WEAPON =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.ITEM_STACK);
    static final EntityDataAccessor<String> DATA_INTERCEPTOR_ATTACK_MODE =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.STRING);
    /** 近战攻击动画剩余刻数（0=无动画） */
    static final EntityDataAccessor<Integer> DATA_MELEE_ANIM_TICKS =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.INT);
    /** 实例键（来源物品 ID）：同步到客户端，使客户端能按覆盖表镜像解析实例参数 */
    static final EntityDataAccessor<String> DATA_INSTANCE_KEY =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<Integer> DATA_FACING_TARGET =
            SynchedEntityData.defineId(WingmanConstructEntity.class, EntityDataSerializers.INT);
    private static final int NO_TARGET = -1;

    // ===== 拦截机状态 =====
    /** 上一次同步到客户端的有效武器（用于检测玩家手持物品变化） */
    private ItemStack lastSyncedEffectiveWeapon = ItemStack.EMPTY;

    /** 武器攻击独立冷却（per-entity，因为每个实体独立攻击） */
    private int weaponAttackCooldown = 0;

    /** 上一次追踪的目标（用于检测目标变更，通知攻击模式管理器） */
    private LivingEntity lastTrackedTarget = null;

    /** 获取当前追踪的目标（供攻击模式使用，因为僚机不使用原版 setTarget()） */
    public LivingEntity getLastTrackedTarget() {
        return lastTrackedTarget;
    }

    /** 连击锁定标记：点射连发期间临时提升reach+3 */
    private static final String BURST_LOCK_KEY = "InterceptorBurstLock";

    /** 近战攻击动画持续刻数 */
    public static final int MELEE_ANIM_DURATION = 10;

    // ===== 近战冲锋状态 =====
    /** 是否正在近战冲锋 */
    private boolean meleeCharging = false;
    /** 上一次武器攻击总冷却（用于判断80%阈值触发冲锋） */
    private int lastWeaponCooldownTotal = 0;
    /** 近战冲锋加速度（格/刻²） */
    private static final double MELEE_CHARGE_ACCELERATION = 0.1;
    /** 近战冲锋最大转向速度（度/刻） */
    private static final float MELEE_CHARGE_TURN_SPEED = 15.0f;

    /** 武器伤害修饰符的ID，用于在武器切换时移除旧修饰符 */
    private static final ResourceLocation WEAPON_DAMAGE_MODIFIER_ID =
            new ResourceLocation("gytrinket", "interceptor_weapon_damage");

    /** 将 ResourceLocation 修饰符ID 转换为 1.20.1 AttributeModifier 使用的 UUID */
    private static UUID weaponModifierUuid() {
        return UUID.nameUUIDFromBytes(WEAPON_DAMAGE_MODIFIER_ID.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 设置连击锁定状态 */
    public void setBurstLock(boolean locked) {
        this.getPersistentData().putBoolean(BURST_LOCK_KEY, locked);
    }

    /** 获取连击锁定状态 */
    public boolean isBurstLocked() {
        return this.getPersistentData().getBoolean(BURST_LOCK_KEY);
    }

    /** 供 Strategy 设置武器攻击冷却 */
    public void setWeaponAttackCooldown(int cooldown) {
        this.weaponAttackCooldown = cooldown;
    }

    /** 触发近战攻击动画（服务端调用，同步到客户端渲染） */
    public void startMeleeAttackAnimation() {
        if (!this.getLevel().isClientSide) {
            this.entityData.set(DATA_MELEE_ANIM_TICKS, MELEE_ANIM_DURATION);
        }
    }

    /** 是否正在近战冲锋 */
    public boolean isMeleeCharging() {
        return meleeCharging;
    }

    /** 结束近战冲锋 */
    public void endMeleeCharge() {
        this.meleeCharging = false;
    }

    /** 供 Strategy 获取拦截机武器（从Manager读取） */
    public ItemStack getInterceptorWeaponForStrategy() {
        return getInterceptorWeaponFromManager();
    }

    public WingmanConstructEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.baseMaxHealth = MechanicValueDefs.defaultValueOf("wingman_module_items", "base_health", 24);
        this.baseAttackDamage = MechanicValueDefs.defaultValueOf("wingman_module_items", "base_damage", 0.5);
    }

    public WingmanConstructEntity(Level level, UUID ownerUUID, WingmanConstruct wingmanConstruct) {
        this(ModEntities.WINGMAN_CONSTRUCT.get(), level);
        setOwnerUUID(ownerUUID);
        this.wingmanConstruct = wingmanConstruct;
        setInstanceKey(wingmanConstruct.getInstanceKey());
    }

    // ===== 实例化参数（来源物品 ID 相同的僚机共用一套物品级参数，修改即时生效） =====

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @javax.annotation.Nullable
    @Override
    public String getInstanceKey() {
        // 客户端优先读取同步数据（网络生成包携带），服务端读实体数据未设置时回退字段
        String synced = this.entityData.get(DATA_INSTANCE_KEY);
        return (synced != null && !synced.isEmpty()) ? synced : instanceKey;
    }

    public void setInstanceKey(@javax.annotation.Nullable String instanceKey) {
        this.instanceKey = instanceKey;
        this.entityData.set(DATA_INSTANCE_KEY, instanceKey == null ? "" : instanceKey);
    }

    /**
     * 解析实例参数值；实例键为空（非实例化路径）或环境不完整时返回 fallback。
     * 服务端走 DefsManager 服务端覆盖表；逻辑客户端（集成服不可达）按同步的实例键走客户端覆盖表镜像，
     * 保证客户端表现与服务端实际生效数值一致。
     */
    private double resolveInstanceParam(String paramKey, double fallback) {
        String key = getInstanceKey();
        if (key == null) return fallback;
        if (this.getLevel().isClientSide) {
            return WingmanInstanceParams.resolveClient(key, paramKey);
        }
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || getOwnerUUID() == null) return fallback;
        return WingmanInstanceParams.resolve(server, key, paramKey);
    }

    /** 实例攻击间隔（秒）；0 表示未定义，沿用 Config 默认 */
    public float getInstanceAttackInterval() {
        return (float) resolveInstanceParam(WingmanInstanceParams.KEY_ATTACK_INTERVAL, 0.0D);
    }

    /** 僚机基础攻击间隔（秒）：物品级定义优先，否则 Config 默认 */
    public float getBaseAttackInterval() {
        float iv = getInstanceAttackInterval();
        return iv > 0 ? iv : (float) MechanicValueDefs.defaultValueOf("wingman_module_items", "attack_interval", 1);
    }

    /** 实例攻击范围（格）；0 表示未定义，沿用 Config 默认 */
    public float getInstanceAttackRange() {
        return (float) resolveInstanceParam(WingmanInstanceParams.KEY_ATTACK_RANGE, 0.0D);
    }

    /** 僚机基础攻击范围（格）：物品级定义优先，否则 Config 默认 */
    public float getBaseAttackRange() {
        float range = getInstanceAttackRange();
        return range > 0 ? range : (float) MechanicValueDefs.defaultValueOf("wingman_module_items", "attack_range", 20);
    }

    /** 僚机基础生命值：物品级定义优先（属性刷新与恢复路径即时生效），否则构造时写入的 Config 默认 */
    @Override
    public double getBaseMaxHealth() {
        return resolveInstanceParam(WingmanInstanceParams.KEY_BASE_HEALTH, super.getBaseMaxHealth());
    }

    /** 僚机基础伤害（爆破弹）：物品级定义优先，否则构造时写入的 Config 默认 */
    @Override
    public double getBaseAttackDamage() {
        return resolveInstanceParam(WingmanInstanceParams.KEY_BASE_DAMAGE, super.getBaseAttackDamage());
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_INTERCEPTOR_MODE, false);
        this.entityData.define(DATA_INTERCEPTOR_WEAPON, ItemStack.EMPTY);
        this.entityData.define(DATA_INTERCEPTOR_ATTACK_MODE, InterceptorAttackMode.MELEE.getSerializedName());
        this.entityData.define(DATA_MELEE_ANIM_TICKS, 0);
        this.entityData.define(DATA_INSTANCE_KEY, "");
        this.entityData.define(DATA_FACING_TARGET, NO_TARGET);
    }

    // ===== 拦截机统一查询方法（从Manager读取，所有僚机共享同一份数据） =====

    /** 查询拦截机模式（从WingmanManager缓存读取，事件驱动更新） */
    private boolean getInterceptorMode() {
        Entity owner = this.getOwner();
        if (owner instanceof Player player) {
            return WingmanManager.getInstance().hasInterceptorModule(player);
        }
        return false;
    }

    /** 查询拦截机武器（从InterceptorWeaponManager读取） */
    private ItemStack getInterceptorWeaponFromManager() {
        UUID ownerUUID = this.getOwnerUUID();
        if (ownerUUID != null) {
            return InterceptorWeaponManager.getWeapon(ownerUUID);
        }
        return ItemStack.EMPTY;
    }

    /** 查询拦截机攻击模式（从InterceptorWeaponManager读取） */
    private InterceptorAttackMode getInterceptorAttackModeFromManager() {
        UUID ownerUUID = this.getOwnerUUID();
        if (ownerUUID != null) {
            return InterceptorWeaponManager.getAttackMode(ownerUUID);
        }
        return InterceptorAttackMode.MELEE;
    }

    /**
     * 获取拦截机使用的有效武器。
     * 优先使用拦截机专属武器（Manager），其次使用玩家主手物品。
     */
    private ItemStack getEffectiveWeapon(Player player) {
        ItemStack weapon = getInterceptorWeaponFromManager();
        if (!weapon.isEmpty()) return weapon;
        ItemStack mainHand = player.getMainHandItem();
        if (!mainHand.isEmpty()) return mainHand;
        return ItemStack.EMPTY;
    }

    /**
     * 同步拦截机数据到客户端（从Manager统一查询，所有僚机共享同一份数据）
     */
    private void syncInterceptorDataToClient() {
        if (!this.getLevel().isClientSide) {
            boolean mode = getInterceptorMode();
            this.entityData.set(DATA_INTERCEPTOR_MODE, mode);
            // 同步有效武器（显式设置 > 玩家手持），客户端用于渲染
            ItemStack effectiveWeapon = getInterceptorWeaponFromManager();
            if (effectiveWeapon.isEmpty() && mode) {
                Entity owner = this.getOwner();
                if (owner instanceof Player player) {
                    effectiveWeapon = player.getMainHandItem();
                }
            }
            this.entityData.set(DATA_INTERCEPTOR_WEAPON, effectiveWeapon);
            this.lastSyncedEffectiveWeapon = effectiveWeapon.copy();
            this.entityData.set(DATA_INTERCEPTOR_ATTACK_MODE, getInterceptorAttackModeFromManager().getSerializedName());

            // 更新实体 ATTACK_DAMAGE 属性以匹配当前武器
            updateAttackDamageAttribute(effectiveWeapon);
        }
    }

    /**
     * 根据武器更新实体的 ATTACK_DAMAGE 属性
     * 基础值为1.0（玩家基础攻击伤害），加上武器的 ATTACK_DAMAGE 修饰符
     */
    private void updateAttackDamageAttribute(ItemStack weapon) {
        AttributeInstance attr = this.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attr == null) return;

        // 移除之前的武器修饰符
        ModifierHelper.removeModifier(attr, WEAPON_DAMAGE_MODIFIER_ID);

        if (!weapon.isEmpty()) {
            // 遍历武器属性修饰符（1.20.1: Multimap<Attribute, AttributeModifier>）
            for (var entry : weapon.getAttributeModifiers(net.minecraft.world.entity.EquipmentSlot.MAINHAND).entries()) {
                if (entry.getKey().equals(Attributes.ATTACK_DAMAGE)) {
                    AttributeModifier modifier = entry.getValue();
                    attr.addTransientModifier(new AttributeModifier(
                            weaponModifierUuid(),
                            WEAPON_DAMAGE_MODIFIER_ID.toString(),
                            modifier.getAmount(),
                            modifier.getOperation()
                    ));
                    break; // 只取第一个
                }
            }
        }
    }

    /**
     * 外部调用：刷新拦截机数据到客户端（Manager数据变化后调用）
     */
    public void refreshInterceptorData() {
        syncInterceptorDataToClient();
    }

    public WingmanConstruct getWingmanConstruct() {
        return wingmanConstruct;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        // 翼尖与上方挂载超出碰撞箱。俯仰时也要覆盖实体原点下方。
        double radius = 1.25D * getScale();
        return new AABB(position(), position()).inflate(radius);
    }

    // 无物理碰撞飞行时，原版逐个扫描推挤邻居最终也不会施加推力。编队避让独立更新。
    @Override
    protected void pushEntities() {
        if (!noPhysics) super.pushEntities();
    }

    @Override
    public void tick() {
        super.tick();

        LivingEntity owner = getOwner();
        if (this.getLevel().isClientSide) {
            // 客户端按原版位置插值，只负责模型朝向，不查世界或重复执行移动和攻击。
            if (owner != null && owner.isAlive() && isAlive()) {
                int targetId = entityData.get(DATA_FACING_TARGET);
                if (targetId == NO_TARGET) faceOwnerDirection(owner);
                else if (this.getLevel().getEntity(targetId) instanceof LivingEntity target && target.isAlive()) {
                    faceTargetWithPitch(target);
                } else {
                    yBodyRot = getYRot();
                }
            }
            return;
        }

        if (this.tickCount > 100 && this.tickCount % 20 == 0) {
            checkManagerRegistration();
        }

        // 拦截机模式下，检测玩家手持物品变化并同步到客户端（仅当未显式设置武器时）
        boolean interceptor = owner instanceof Player player && WingmanManager.getInstance().hasInterceptorModule(player);
        if (interceptor && getInterceptorWeaponFromManager().isEmpty()) {
            ItemStack currentMainHand = owner.getMainHandItem();
            if (!ItemStack.matches(this.lastSyncedEffectiveWeapon, currentMainHand)) {
                this.entityData.set(DATA_INTERCEPTOR_WEAPON, currentMainHand);
                this.lastSyncedEffectiveWeapon = currentMainHand.copy();
            }
        }

        // 武器攻击独立冷却递减
        if (this.weaponAttackCooldown > 0) {
            this.weaponAttackCooldown--;
        }

        // 近战攻击动画计时器递减（服务端递减，自动同步到客户端）
        int animTicks = this.entityData.get(DATA_MELEE_ANIM_TICKS);
        if (animTicks > 0) this.entityData.set(DATA_MELEE_ANIM_TICKS, animTicks - 1);

        if (this.isNoGravity()) {
            this.setDeltaMovement(this.getDeltaMovement().multiply(0.98, 0.98, 0.98));
        }

        if (owner != null && owner.isAlive() && this.isAlive()) {
            if (shouldRecall(owner)) {
                recallToOwner(owner);
                return;
            }
            WingmanScan scan = ConstructGroupCache.getInstance().wingmanScan(owner, position(), SEARCH_RANGE);
            LivingEntity target = findTarget(owner, scan);
            int targetId = target == null ? NO_TARGET : target.getId();
            if (entityData.get(DATA_FACING_TARGET) != targetId) entityData.set(DATA_FACING_TARGET, targetId);

            if (interceptor && target != lastTrackedTarget) {
                InterceptorAttackModeManager.onTargetChanged(this, lastTrackedTarget, target);
                lastTrackedTarget = target;
            }

            if (target != null) {
                // 近战冲锋逻辑（覆盖正常追击移动）
                boolean isMeleeMode = interceptor && getInterceptorAttackModeFromManager() == InterceptorAttackMode.MELEE;
                if (isMeleeMode && shouldStartMeleeCharge()) {
                    meleeCharging = true;
                }

                if (this.meleeCharging && isMeleeMode) {
                    // 冲锋朝向：先更新朝向（限速15度/刻转向目标7/10身高），再基于新朝向计算移动
                    faceMeleeChargeTarget(target);
                    // 冲锋移动：沿新朝向方向加速
                    meleeChargeMovement(this, target);
                    // 目标消失则结束冲锋
                    if (!target.isAlive()) {
                        endMeleeCharge();
                    }
                } else {
                    if (this.meleeCharging) {
                        endMeleeCharge();
                    }
                    // 正常追击模式
                    pursuitMovement(this, scan, target, interceptor);
                    // 朝向目标（偏航+俯仰插值调整，指向目标高度）
                    faceTargetWithPitch(target);
                }

                // 攻击
                executeAttack(this, owner, target, interceptor);
            } else {
                // 无目标时结束冲锋
                if (this.meleeCharging) {
                    endMeleeCharge();
                }
                // 待机模式
                standbyMovement(this, owner, scan);

                // 朝向玩家方向
                faceOwnerDirection(owner);
            }
        }
    }

    // ===== 追击行为逻辑 =====

    /**
     * 判断是否应开始近战冲锋。
     * 条件：近战模式 + 冷却已完成80%以上 + 当前未在冲锋中
     */
    private boolean shouldStartMeleeCharge() {
        if (this.meleeCharging) return false;
        if (this.lastWeaponCooldownTotal <= 0) return false;
        // 冷却剩余 <= 20%总冷却 = 已完成80%
        return this.weaponAttackCooldown <= this.lastWeaponCooldownTotal * 0.2;
    }

    /**
     * 近战冲锋移动：速度方向始终跟随自身朝向，加速度0.1格/刻。
     * 每刻在朝向方向上增加0.1格/刻的速度，模拟逐渐加速冲刺。
     */
    private void meleeChargeMovement(Entity wingman, LivingEntity target) {
        // 获取当前朝向方向
        float yaw = wingman.getYRot() * (float) Math.PI / 180.0f;
        float pitch = wingman.getXRot() * (float) Math.PI / 180.0f;
        double dirX = -Math.sin(yaw) * Math.cos(pitch);
        double dirY = -Math.sin(pitch);
        double dirZ = Math.cos(yaw) * Math.cos(pitch);

        Vec3 currentMovement = wingman.getDeltaMovement();
        // 在朝向方向上加速
        Vec3 newMovement = currentMovement.add(
                dirX * MELEE_CHARGE_ACCELERATION,
                dirY * MELEE_CHARGE_ACCELERATION,
                dirZ * MELEE_CHARGE_ACCELERATION);

        // 速度上限
        double maxSpeed = MOVE_SPEED * 4.0;
        if (newMovement.length() > maxSpeed) {
            newMovement = newMovement.normalize().scale(maxSpeed);
        }

        wingman.setDeltaMovement(newMovement.scale(VELOCITY_DAMPING));
    }

    /**
     * 近战冲锋朝向：朝目标7/10身高处转向，限速15度/刻。
     */
    private void faceMeleeChargeTarget(LivingEntity target) {
        Vec3 targetPos = target.position().add(0, target.getBbHeight() * 0.7, 0);
        facePositionWithInterpolation(targetPos, MELEE_CHARGE_TURN_SPEED);
    }

    /**
     * 僚机专属朝向：偏航与俯仰均做插值调整，平滑指向目标（含高度差）。
     * <p>
     * 偏航每刻最多转动20度（受 rotationSpeedMultiplier 影响），
     * 俯仰每刻最多转动10度（受 rotationSpeedMultiplier 影响）。
     */
    private void faceTargetWithPitch(LivingEntity target) {
        Vec3 pos = this.position();
        Vec3 targetPos = target.position().add(0, target.getEyeHeight() * 0.5, 0);

        double dx = targetPos.x - pos.x;
        double dy = targetPos.y - pos.y;
        double dz = targetPos.z - pos.z;
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float targetPitch = -(float) (Math.atan2(dy, horizontalDistance) * (180.0 / Math.PI));

        float yawSpeed = 20.0f * (float) getRotationSpeedMultiplier();
        float pitchSpeed = 10.0f * (float) getRotationSpeedMultiplier();

        // 偏航插值（限速）
        float currentYaw = this.getYRot();
        float deltaYaw = targetYaw - currentYaw;
        while (deltaYaw > 180.0f) deltaYaw -= 360.0f;
        while (deltaYaw < -180.0f) deltaYaw += 360.0f;
        float newYaw = currentYaw + Mth.clamp(deltaYaw, -yawSpeed, yawSpeed);

        // 俯仰插值（限速）
        float currentPitch = this.getXRot();
        float newPitch = currentPitch + Mth.clamp(targetPitch - currentPitch, -pitchSpeed, pitchSpeed);

        this.setYRot(newYaw);
        this.setXRot(newPitch);
        this.setYHeadRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;
    }

    /**
     * 搜索目标
     * 标记可以放宽索敌和追击范围，实际开火仍检查武器射程。
     */
    private LivingEntity findTarget(LivingEntity owner, WingmanScan scan) {
        Player player = owner instanceof Player p ? p : null;
        return findTarget(owner, SEARCH_RANGE, scan.targets(), entity -> {
            if (entity == owner || entity == this) return false;
            if (!entity.isAlive()) return false;
            if (entity instanceof net.minecraft.world.entity.animal.AbstractGolem) return false;
            // 排除玩家自己的构造体（避免友伤）
            if (isOwnConstruct(entity, owner.getUUID())) return false;
            if (!HostileTargetManager.shouldAttackPlayer(entity, player)) return false;
            return entity.distanceToSqr(owner) <= PLAYER_MAX_TARGET_RANGE * PLAYER_MAX_TARGET_RANGE
                    || (HostileTargetManager.withinMarkedFollowRange(owner, entity)
                        && HostileTargetManager.isMarkedBy(owner.getUUID(), entity));
        });
    }

    /**
     * 追击模式移动逻辑
     * <p>
     * 根据与目标的距离执行不同的移动策略：
     * - 距离>远距：向自身朝向移动，速度随距离增加（每额外1格+10%）
     * - 距离中远：以慢速接近目标
     * - 距离理想：保持位置，仅调整高度
     * - 距离过近：以慢速离开目标
     * 高度保持在目标身高的80%-100%之间
     * 所有状态下都叠加Boid集群力（分离+聚合+对齐）
     */
    private void pursuitMovement(Entity wingman, WingmanScan scan, LivingEntity target, boolean interceptor) {
        Vec3 pos = wingman.position();
        Vec3 targetPos = target.position();

        double dx = pos.x - targetPos.x;
        double dz = pos.z - targetPos.z;
        double horizontalDist = Math.sqrt(dx * dx + dz * dz);

        // 根据攻击模式确定追击距离
        double idealDistMin, idealDistMax, farDist;
        if (interceptor) {
            InterceptorWeaponMode weaponMode = InterceptorAttackModeManager.getCurrentWeaponMode(this);
            double[] range = weaponMode != null
                    ? weaponMode.getIdealDistanceRange(this)
                    : new double[]{6.0, 7.0, 8.0};
            idealDistMin = range[0];
            idealDistMax = range[1];
            farDist = range[2];
        } else {
            // 正常僚机：保持6-8格
            idealDistMin = 6.0;
            idealDistMax = 7.0;
            farDist = 8.0;
        }

        double speed = 0;
        Vec3 direction = Vec3.ZERO;
        float yaw = wingman.getYRot() * (float) Math.PI / 180.0f;
        float moveMultiplier = (float) ((com.gytrinket.gytrinket.core.entity.construct.IConstructEntity) wingman).getMoveSpeedMultiplier();

        if (horizontalDist > farDist) {
            // 远距离：向朝向方向移动，速度随距离增加（每额外1格+10%）
            float excessDistance = (float) (horizontalDist - farDist);
            float speedMultiplier = 1.0f + excessDistance * 0.10f;
            speed = MOVE_SPEED * speedMultiplier * moveMultiplier;
            direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
        } else if (horizontalDist > idealDistMax) {
            // 中远距离：慢速接近目标
            speed = LEAVE_SPEED;
            Vec3 toTarget = targetPos.subtract(pos).normalize();
            direction = new Vec3(toTarget.x, 0, toTarget.z).normalize();
        } else if (horizontalDist > idealDistMin) {
            // 理想距离：不水平移动，仅调整高度
            speed = 0;
            direction = Vec3.ZERO;
        } else {
            // 过近：慢速离开目标
            speed = LEAVE_SPEED;
            Vec3 awayDirection = pos.subtract(targetPos).normalize();
            direction = new Vec3(awayDirection.x, 0, awayDirection.z).normalize();
        }

        // 高度调整逻辑：目标身高的80%-100%
        double targetHeightMin = targetPos.y + target.getBbHeight() * 0.8;
        double targetHeightMax = targetPos.y + target.getBbHeight() * 1.0;

        Vec3 verticalDirection = Vec3.ZERO;

        if (pos.y >= targetHeightMin && pos.y <= targetHeightMax) {
            // 在目标高度范围内
        } else if (pos.y > targetHeightMax) {
            double heightDiff = pos.y - targetHeightMax;
            double speedFactor = 1.0 + heightDiff * 0.5;
            verticalDirection = new Vec3(0, -HEIGHT_ADJUST_SPEED * speedFactor, 0);
        } else if (pos.y < targetHeightMin) {
            double heightDiff = targetHeightMin - pos.y;
            double speedFactor = 1.0 + heightDiff * 0.5;
            verticalDirection = new Vec3(0, HEIGHT_ADJUST_SPEED * speedFactor, 0);
        }

        // 合并水平和垂直方向
        Vec3 finalMovement = direction.scale(speed);
        if (verticalDirection != Vec3.ZERO) {
            finalMovement = finalMovement.add(verticalDirection);
        }

        applyBoidAndSetMovement(wingman, scan, finalMovement);
    }

    @Override
    protected void recallToOwner(LivingEntity owner) {
        clearTargetMemory(owner);
        entityData.set(DATA_FACING_TARGET, NO_TARGET);
        if (lastTrackedTarget != null) {
            InterceptorAttackModeManager.onTargetChanged(this, lastTrackedTarget, null);
            lastTrackedTarget = null;
        }
        endMeleeCharge();
        teleportTo(owner.getX(), owner.getY() + STANDBY_HEIGHT, owner.getZ());
        setDeltaMovement(Vec3.ZERO);
    }

    private void standbyMovement(Entity wingman, LivingEntity owner, WingmanScan scan) {
        Vec3 pos = wingman.position();
        Vec3 ownerPos = owner.position();
        float moveMultiplier = (float) ((com.gytrinket.gytrinket.core.entity.construct.IConstructEntity) wingman).getMoveSpeedMultiplier();

        Vec3 standbyTarget = ownerPos.add(0, STANDBY_HEIGHT, 0);

        double dx = pos.x - ownerPos.x;
        double dz = pos.z - ownerPos.z;
        double horizontalDist = Math.sqrt(dx * dx + dz * dz);

        if (horizontalDist > 20.0) {
            recallToOwner(owner);
            return;
        }

        Vec3 toOwner = new Vec3(ownerPos.x - pos.x, 0, ownerPos.z - pos.z);
        Vec3 horizontalDir = toOwner.lengthSqr() > 0.001 ? toOwner.normalize() : Vec3.ZERO;

        Vec3 verticalDir = Vec3.ZERO;
        double heightDiff = standbyTarget.y - pos.y;
        if (Math.abs(heightDiff) > 0.3) {
            double heightSpeed = HEIGHT_ADJUST_SPEED * (1.0 + Math.abs(heightDiff) * 0.5);
            verticalDir = new Vec3(0, Math.signum(heightDiff) * heightSpeed, 0);
        }

        Vec3 finalMovement = Vec3.ZERO;

        if (horizontalDist > STANDBY_RANGE) {
            double speedBoost = 1.0 + (horizontalDist - STANDBY_RANGE) * 0.2;
            finalMovement = horizontalDir.scale(MOVE_SPEED * speedBoost * moveMultiplier);
        } else if (horizontalDist > 3.0) {
            finalMovement = horizontalDir.scale(LEAVE_SPEED);
        }

        if (verticalDir != Vec3.ZERO) {
            finalMovement = finalMovement.add(verticalDir);
        }

        applyBoidAndSetMovement(wingman, scan, finalMovement);
    }

    /**
     * 应用boid力、速度限制和阻尼，然后设置移动向量
     */
    private void applyBoidAndSetMovement(Entity wingman, WingmanScan scan, Vec3 movement) {
        // 叠加Boid集群力（分离+聚合+对齐）
        Vec3 boidForce = BoidHelper.calculateBoidForce(wingman, scan.neighbors(), BOID_CONFIG);
        Vec3 finalMovement = movement.add(boidForce);

        // 限制最大速度
        double maxSpeed = MOVE_SPEED * 2.0;
        if (finalMovement.length() > maxSpeed) {
            finalMovement = finalMovement.normalize().scale(maxSpeed);
        }

        // 速度阻尼
        wingman.setDeltaMovement(finalMovement.scale(VELOCITY_DAMPING));
    }

    // ===== 攻击逻辑 =====

    private void executeAttack(Entity wingman, LivingEntity owner, LivingEntity target, boolean interceptor) {
        if (attackCooldown > 0 && (!interceptor || weaponAttackCooldown > 0)) return;

        double attackRange = getBaseAttackRange();
        if (wingman.distanceToSqr(target) > attackRange * attackRange) return;

        // 爆破弹攻击（始终可用，独立冷却）
        executeExplosiveAttack(owner, target);

        // 拦截机模式：额外执行武器攻击（独立冷却）
        if (interceptor && owner instanceof Player player) {
            executeInterceptorWeaponAttack(player, target);
        }
    }

    /**
     * 爆破弹攻击（僚机常规攻击，正常攻击速度）
     */
    private void executeExplosiveAttack(LivingEntity owner, LivingEntity target) {
        if (this.attackCooldown > 0) return;

        var rate = beginAttack(getBaseAttackInterval(), 1.0D);
        fireExplosiveProjectiles(owner, target, rate.overflowDamageMultiplier());
    }

    /**
     * 拦截机武器攻击逻辑（独立于爆破弹冷却）
     * 拦截机自己使用武器攻击，不操控玩家
     */
    private void executeInterceptorWeaponAttack(Player player, LivingEntity target) {
        if (this.weaponAttackCooldown > 0) {
            return;
        }

        // 获取有效武器
        ItemStack weapon = getEffectiveWeapon(player);
        if (weapon.isEmpty()) {
            return;
        }

        // 模块模式：攻击前检查（充能/点射可能阻止攻击）
        if (!InterceptorAttackModeManager.onPreAttack(this, target, weapon, player)) {
            // 攻击被模块模式阻止，设置1tick冷却防止每tick重试
            this.weaponAttackCooldown = 1;
            return;
        }

        // 近战冲锋中：检查目标是否在近战范围内
        boolean isMeleeMode = getInterceptorAttackModeFromManager() == InterceptorAttackMode.MELEE;
        if (isMeleeMode && this.meleeCharging) {
            double[] range = InterceptorAttackModeManager.getCurrentWeaponMode(this).getIdealDistanceRange(this);
            double reachDistance = range[1];
            double distance = this.distanceTo(target);
            if (distance > reachDistance) {
                // 冲锋期间目标不在范围内：保留冷却为0，等待进入范围
                return;
            }
        }

        // 近战模式：在攻击执行前触发挥砍动画（无论是否命中，只要有攻击意图就播放）
        if (isMeleeMode) {
            startMeleeAttackAnimation();
        } else {
            triggerAttackAnimation();
        }

        int baseCooldown = InterceptorAttackModeManager.attackWithCooldown(this, target, weapon, player);

        // 模块模式修改冷却
        int modifiedCooldown = InterceptorAttackModeManager.modifyCooldown(baseCooldown, this, player);
        this.weaponAttackCooldown = modifiedCooldown;
        this.lastWeaponCooldownTotal = modifiedCooldown;

        // 近战攻击命中后结束冲锋
        if (isMeleeMode && this.meleeCharging) {
            endMeleeCharge();
        }

        // 模块模式：攻击后通知
        InterceptorAttackModeManager.onPostAttack(this, target, weapon, player);
    }

    /**
     * 发射多枚爆破弹
     * <p>
     * 例：5发布局（俯视）：
     *       中心(前)
     *     左1  右1
     *   左2      右2
     */
    private void fireExplosiveProjectiles(LivingEntity owner, LivingEntity target, double overflow) {
        if (this.getLevel().isClientSide) return;

        Vec3 wingmanPos = this.position();
        Vec3 targetPos = target.position().add(0, target.getEyeHeight() * 0.5, 0);
        // 使用属性系统计算有效爆破弹数量（底数来自Config + construct_wingman_explosive_count_base）
        ConstructType type =
                ConstructManager.getInstance()
                        .getConstructType(WingmanConstructTypes.WINGMAN);
        int projectileCount = type != null
                ? ConstructAttributeApplier.getEffectiveExplosiveCount(owner.getUUID(), type)
                : Config.getWingmanExplosiveCount();
        float damage = (float) this.getBaseAttackDamage();

        // 缓存中心发射方向（所有爆破弹共用，保证平行飞行）
        Vec3 centerDirection = targetPos.subtract(wingmanPos).normalize();

        // 平行齐射共享速度和偏移基向量；每发仅计算标量坐标。
        double horizontal = Math.sqrt(centerDirection.x * centerDirection.x + centerDirection.z * centerDirection.z);
        double rightX = horizontal < 1.0E-3 ? 0.0 : -centerDirection.z / horizontal;
        double rightZ = horizontal < 1.0E-3 ? 1.0 : centerDirection.x / horizontal;
        double launchY = wingmanPos.y + getBbHeight() * 0.5;
        Vec3 velocity = centerDirection.scale(1.3F);
        for (int i = 0; i < projectileCount; i++) {
            int tier = (i + 1) / 2;
            double side = ((i & 1) == 1 ? tier : -tier) * LAUNCH_SPACING;
            double back = tier * TIER_BACK_OFFSET;
            ExplosiveProjectile projectile = new ExplosiveProjectile(
                this.getLevel(), this, damage, overflow
            );
            projectile.setPos(wingmanPos.x + (rightX * side - centerDirection.x * back),
                    launchY - centerDirection.y * back,
                    wingmanPos.z + (rightZ * side - centerDirection.z * back));
            projectile.setDeltaMovement(velocity);
            projectile.launch();
        }
        if (projectileCount > 0) {
            this.triggerAttackAnimation();
        }
    }

    // ===== 属性和动画 =====

    public static AttributeSupplier.Builder createAttributes() {
        // 注册时使用默认值，实际值由applyAttributeModifiers()从Config覆盖
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 24.0)
            .add(Attributes.FOLLOW_RANGE, 16.0)
            .add(Attributes.ATTACK_DAMAGE, 0.5);
    }

    // ===== 抽象方法实现 =====

    @Override
    protected void addTypeSpecificSaveData(CompoundTag tag) {
        // 拦截机武器/攻击模式数据不再保存到实体NBT，统一从Manager查询
        String key = getInstanceKey();
        if (key != null) {
            tag.putString("instance_key", key);
        }
    }

    @Override
    protected void readTypeSpecificSaveData(CompoundTag tag) {
        // 拦截机武器/攻击模式数据不再从实体NBT读取，统一从Manager查询
        // 实体恢复后从Manager同步到客户端
        if (tag.contains("instance_key")) {
            setInstanceKey(tag.getString("instance_key"));
        }
        syncInterceptorDataToClient();
    }

    @Override
    public String getConstructTypeId() {
        return WingmanConstructTypes.WINGMAN;
    }

    @Override
    public boolean shouldShowName() {
        // 不渲染僚机上方显示"僚机"的名牌
        return false;
    }

    @Override
    public boolean hasCustomName() {
        // 彻底屏蔽名牌的另一个渲染分支（hasCustomName && 正在注视），
        // 即使旧存档中残留 CustomName 数据也不会显示名牌
        return false;
    }

    @Override
    protected void onRemoveFromConstructManager() {
        super.onRemoveFromConstructManager();
        // 清除拦截机攻击模式状态
        InterceptorAttackModeManager.clearAllModules(this);
    }

    @Override
    public Set<String> getInstanceTags() {
        Set<String> tags = super.getInstanceTags();
        if (wingmanConstruct != null) {
            tags.addAll(wingmanConstruct.getCurrentTags());
        }
        return tags;
    }

    @Override
    protected ConstructData createConstructDataForRegistration(ServerPlayer ownerPlayer) {
        WingmanConstructData newData = new WingmanConstructData(
            WingmanConstructTypes.WINGMAN,
            this.getUUID(),
            this.getBaseMaxHealth()
        );
        // 快照/注册数据必须携带实例键：实例化僚机退出待机时 restore 依赖它重建，缺失会被拒绝恢复
        newData.setInstanceKey(this.getInstanceKey());
        return newData;
    }

    // ===== 拦截机模式 Getter（供外部查询，从Manager读取） =====

    public boolean isInterceptorMode() {
        return getInterceptorMode();
    }

    public InterceptorAttackMode getInterceptorAttackMode() {
        return getInterceptorAttackModeFromManager();
    }

    public ItemStack getInterceptorWeapon() {
        return getInterceptorWeaponFromManager();
    }
    @Override
    protected float getConstructDeathSoundPitch() {
        return 0.90F;
    }

    @Override
    protected float getConstructDeathSoundVolume() {
        return 0.85F;
    }

    // ===== 开火攻击后坐动画事件（零额外网络包） =====

    /** 实体事件字节：僚机齐射爆破弹或远程攻击（触发客户端后坐微震动画） */
    public static final byte EVENT_ATTACK = 62;

    private float clientLastAttackTick = -1000.0F;
    private boolean clientAttackAlternate = false;

    /** 服务端在齐射攻击时调用，通知客户端播放后坐动画 */
    public void triggerAttackAnimation() {
        if (!this.getLevel().isClientSide) {
            this.getLevel().broadcastEntityEvent(this, EVENT_ATTACK);
        }
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_ATTACK) {
            this.clientLastAttackTick = (float) this.tickCount;
            this.clientAttackAlternate = !this.clientAttackAlternate;
            return;
        }
        super.handleEntityEvent(id);
    }

    public float getTicksSinceAttack(float partialTick) {
        return (this.tickCount + partialTick) - this.clientLastAttackTick;
    }

    public float getAttackRecoilSideSign() {
        return this.clientAttackAlternate ? 1.0F : -1.0F;
    }

}
