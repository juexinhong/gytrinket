package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.shared.construct.FormationRelay;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.IDroneBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.IDroneSpecialBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.DroneSpecialBehaviorManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.PursuitBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.FormationBehavior;
import com.gytrinket.gytrinket.core.entity.construct.drone.behavior.SelfDestructBehavior;
import com.gytrinket.gytrinket.core.explosion.SimulatedExplosion;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 无人机构造体实体类
 * <p>
 * 作为无人机系统的核心实体，负责处理无人机的行为逻辑、朝向控制、攻击执行等。
 * 支持三种阵列类型：环绕阵列(ORBIT)、追击阵列(PURSUIT)、待机阵列(STANDBY)。
 * 通过效果标签(EffectTag)可扩展无人机能力：突击(ASSAULT)增加攻击速度，防御(DEFENSE)增加生命值。
 */
public class DroneConstructEntity extends AbstractConstructEntity {

    /**
     * 无人机效果标签枚举
     * ASSAULT: 突击标签，提升攻击速度
     * DEFENSE: 防御标签，提升生命值
     * COMMANDER: 指挥官标签，用于列队阵列的指挥官无人机
     */
    public enum DroneEffectTag {
        ASSAULT,
        DEFENSE,
        COMMANDER
    }

    private static final EntityDataAccessor<Integer> DATA_ARRAY_TYPE = SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_EFFECT_TAGS = SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.INT);
    /** 最终指令自爆状态（同步到客户端，客户端 tick 同样跳过阵列位置更新，避免模型渲染位置与实体脱节） */
    private static final EntityDataAccessor<Boolean> DATA_EXPLODING = SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.BOOLEAN);
    /** 实例键（来源物品 ID）：同步到客户端，使客户端能按覆盖表镜像解析实例参数（攻击范围/索敌范围等） */
    private static final EntityDataAccessor<String> DATA_INSTANCE_KEY = SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.STRING);
    private static final int NO_FACING_TARGET = -1;
    private static final EntityDataAccessor<Integer> DATA_FACING_TARGET =
            SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.INT);

    // 高 32 位为成员总数，低 32 位为槽位。仅在队形发生变化时同步。
    private static final EntityDataAccessor<Long> DATA_SLOT =
            SynchedEntityData.defineId(DroneConstructEntity.class, EntityDataSerializers.LONG);
    private long slotTick = Long.MIN_VALUE;
    private final FormationRelay relay = new FormationRelay();
    private FormationRelay downstream;

    void linkFormation(DroneConstructEntity next) {
        downstream = next == null ? null : next.relay;
    }

    private final Set<DroneEffectTag> effectTags = new HashSet<>();

    // 计时和速度与其他冲锋参数共用实体持久化数据，移动和自爆读取同一份值。
    private static final String TAG_EXPLOSION_TIMER = "NDETimer";
    private static final String TAG_EXPLOSION_SPEED = "NDESpeed";

    /** 存储对应的 DroneConstruct 引用 */
    private DroneConstruct droneConstruct;

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @Nullable
    private String instanceKey;

    // 列队阵列相关字段
    private int droneIndex = 0;
    private int totalDrones = 1;
    private boolean isLeftSide = true;
    private int sideIndex = 0;
    private int wingIndex = 0;
    private boolean isWingEndDrone = true;
    private boolean isCommander = false;

    /**
     * 基础构造函数，由Minecraft实体系统调用
     */
    public DroneConstructEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.baseMaxHealth = com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "base_health", 5.0);
        this.baseAttackDamage = com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "base_damage", 0.3);
    }

    /**
     * 带所有者和构造体数据的构造函数
     */
    public DroneConstructEntity(Level level, UUID ownerUUID, DroneConstruct droneConstruct) {
        this(ModEntities.DRONE_CONSTRUCT.get(), level);
        setOwnerUUID(ownerUUID);
        this.droneConstruct = droneConstruct;
        setInstanceKey(droneConstruct.getInstanceKey());
        // 攻击冷却错峰：随机偏移0-40 tick，避免所有无人机同时开火
        this.attackCooldown = level.random.nextInt(40);
    }

    // ===== 实例化参数（来源物品 ID 相同的无人机共用一套物品级参数，修改即时生效） =====

    /** 实例键（来源物品 ID），非实例化路径为 null */
    @Nullable
    @Override
    public String getInstanceKey() {
        // 客户端优先读取同步数据（网络生成包携带），服务端读实体数据未设置时回退字段
        String synced = this.entityData.get(DATA_INSTANCE_KEY);
        return (synced != null && !synced.isEmpty()) ? synced : instanceKey;
    }

    public void setInstanceKey(@Nullable String instanceKey) {
        this.instanceKey = instanceKey;
        this.entityData.set(DATA_INSTANCE_KEY, instanceKey == null ? "" : instanceKey);
    }

    /**
     * 解析实例参数值；实例键为空（非实例化路径）或环境不完整时返回 fallback。
     * 服务端走 DefsManager 服务端覆盖表；逻辑客户端（集成服不可达）按同步的实例键走客户端覆盖表镜像，
     * 保证客户端模型渲染/朝向决策与服务端实际生效数值一致。
     */
    private double resolveInstanceParam(String paramKey, double fallback) {
        String key = getInstanceKey();
        if (key == null) return fallback;
        if (this.level().isClientSide) {
            return DroneInstanceParams.resolveClient(this.level().registryAccess(), key, paramKey);
        }
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || getOwnerUUID() == null) return fallback;
        return DroneInstanceParams.resolve(server, key, paramKey);
    }

    /** 实例攻击间隔（秒）；0 表示未定义，沿用全局默认 */
    public float getInstanceAttackInterval() {
        return (float) resolveInstanceParam(DroneInstanceParams.KEY_ATTACK_INTERVAL, 0.0D);
    }

    /** 无人机基础攻击间隔（秒）：物品级定义优先，否则全局默认 */
    public float getBaseAttackInterval() {
        float iv = getInstanceAttackInterval();
        return iv > 0 ? iv : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "attack_interval", 0.5);
    }

    /** 翼根和常规无人机写入冷却，列队其他成员由上游令牌调度，伤害仍按自己的攻速计算。 */
    public float arrayAttackDamage(String arraySet, boolean startCooldown) {
        var server = getServer();
        UUID owner = getOwnerUUID();
        double speed = DroneArrayParams.getAttackSpeedMultiplier(server, owner, arraySet);
        var rate = attackRate(getBaseAttackInterval(), speed, 1.0D);
        if (startCooldown) setAttackCooldown(rate.cooldownTicks());
        double damage = getAttributeValue(Attributes.ATTACK_DAMAGE)
                * DroneArrayParams.getDamageMultiplier(server, owner, arraySet);
        return rate.scaleDamage(damage);
    }

    /** 环绕、守卫和追击共用弹道，由 shoot 统一归一化瞄准方向。 */
    public void fireArrayBullet(LivingEntity owner, LivingEntity target, String arraySet) {
        if (level().isClientSide) return;

        float damage = arrayAttackDamage(arraySet, true);
        DroneBullet bullet = new DroneBullet(level(), this, damage);
        bullet.setPos(getX(), getY() + 0.4, getZ());
        bullet.shoot(target.getX() - getX(), target.getY() + target.getEyeHeight() * 0.5 - getY(),
                target.getZ() - getZ(), 1.3F, 0.0F);
        bullet.launch();
        triggerAttackAnimation();
    }

    /** 实例攻击范围（格）；0 表示未定义，沿用全局默认 */
    public float getInstanceAttackRange() {
        return (float) resolveInstanceParam(DroneInstanceParams.KEY_ATTACK_RANGE, 0.0D);
    }

    /** 实例索敌范围（格）；0 表示未定义，沿用全局默认 */
    public float getInstanceTargetRange() {
        return (float) resolveInstanceParam(DroneInstanceParams.KEY_TARGET_RANGE, 0.0D);
    }

    /** 无人机基础攻击范围（格）：物品级定义优先，否则全局默认 */
    public float getBaseAttackRange() {
        float range = getInstanceAttackRange();
        return range > 0 ? range : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "attack_range", 8.0);
    }

    /** 无人机基础索敌范围（格）：物品级定义优先，否则全局默认 */
    public float getBaseTargetRange() {
        float range = getInstanceTargetRange();
        return range > 0 ? range : (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "target_range", 8.0);
    }

    /** 有效攻击范围（格）：基础攻击范围 × 阵列攻击范围倍率（服务端按 uuid，客户端按 owner 镜像解析） */
    public float getEffectiveAttackRange(String arraySet) {
        double mult;
        net.minecraft.server.MinecraftServer srv = getServer();
        if (srv != null) {
            mult = DroneArrayParams.getAttackRangeMultiplier(srv, getOwnerUUID(), arraySet);
        } else {
            mult = DroneArrayParams.resolveForOwner(getOwner(), arraySet,
                    DroneArrayParams.KEY_ATTACK_RANGE, DroneArrayParams.defaultRangeMultiplier(arraySet));
        }
        return (float) (getBaseAttackRange() * mult);
    }

    /** 有效索敌范围（格）：基础索敌范围 × 阵列索敌范围倍率（服务端按 uuid，客户端按 owner 镜像解析） */
    public float getEffectiveTargetRange(String arraySet) {
        double mult;
        net.minecraft.server.MinecraftServer srv = getServer();
        if (srv != null) {
            mult = DroneArrayParams.getTargetRangeMultiplier(srv, getOwnerUUID(), arraySet);
        } else {
            mult = DroneArrayParams.resolveForOwner(getOwner(), arraySet,
                    DroneArrayParams.KEY_TARGET_RANGE, DroneArrayParams.defaultTargetRangeMultiplier(arraySet));
        }
        return (float) (getBaseTargetRange() * mult);
    }

    @Override
    public double getBaseMaxHealth() {
        return resolveInstanceParam(DroneInstanceParams.KEY_BASE_HEALTH, super.getBaseMaxHealth());
    }

    @Override
    public double getBaseAttackDamage() {
        return resolveInstanceParam(DroneInstanceParams.KEY_BASE_DAMAGE, super.getBaseAttackDamage());
    }

    @Override
    public double getMoveSpeedMultiplier() {
        return super.getMoveSpeedMultiplier()
                * resolveInstanceParam(DroneInstanceParams.KEY_MOVE_SPEED, 1.0D);
    }

    // ===== 同步数据 =====

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ARRAY_TYPE, 0);
        builder.define(DATA_EFFECT_TAGS, 0);
        builder.define(DATA_EXPLODING, false);
        builder.define(DATA_INSTANCE_KEY, "");
        builder.define(DATA_FACING_TARGET, NO_FACING_TARGET);
        builder.define(DATA_SLOT, 1L << 32);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_SLOT.equals(key)) {
            long slot = entityData.get(DATA_SLOT);
            applySlot((int) slot, (int) (slot >>> 32));
        }
        if (DATA_ARRAY_TYPE.equals(key) || DATA_EXPLODING.equals(key)) {
            slotTick = Long.MIN_VALUE;
            downstream = null;
            relay.clear();
        }
        if (DATA_EFFECT_TAGS.equals(key)) {
            int data = entityData.get(DATA_EFFECT_TAGS);
            effectTags.clear();
            for (DroneEffectTag effectTag : DroneEffectTag.values()) {
                if ((data & (1 << effectTag.ordinal())) != 0) {
                    effectTags.add(effectTag);
                }
            }
            this.noPhysics = !isDefenseDrone();
            this.refreshDimensions();
        }
    }

    void assignSlot(long tick, int index, int count) {
        if ((slotTick != tick && slotTick != tick - 1) || index != droneIndex || count != totalDrones) relay.clear();
        slotTick = tick;
        long packed = ((long) count << 32) | (index & 0xffffffffL);
        if (entityData.get(DATA_SLOT) != packed) entityData.set(DATA_SLOT, packed);
        else applySlot(index, count);
    }

    private void applySlot(int index, int count) {
        droneIndex = index;
        totalDrones = count;
        int left = (count + 1) / 2;
        isLeftSide = index < left;
        sideIndex = isLeftSide ? index : index - left;
        wingIndex = sideIndex;
        isWingEndDrone = index + 1 == (isLeftSide ? left : count);
    }

    // ===== 阵列类型判定 =====

    @Override
    protected void pushEntities() {
        // 穿透移动的普通无人机不会产生推力。防御机保留原版碰撞和推挤。
        if (!noPhysics) super.pushEntities();
    }

    public boolean isOrbitArray() {
        int index = this.entityData.get(DATA_ARRAY_TYPE);
        return index == 0;
    }

    public boolean isPursuitArray() {
        int index = this.entityData.get(DATA_ARRAY_TYPE);
        return index == 1;
    }

    public boolean isStandbyArray() {
        int index = this.entityData.get(DATA_ARRAY_TYPE);
        return index == 2;
    }

    public boolean isFormationArray() {
        int index = this.entityData.get(DATA_ARRAY_TYPE);
        return index == 3;
    }

    public boolean isGuardArray() {
        int index = this.entityData.get(DATA_ARRAY_TYPE);
        return index == 4;
    }

    public IDroneBehavior getBehavior() {
        if (this.droneConstruct != null) {
            return this.droneConstruct.getBehavior();
        }
        if (isOrbitArray()) {
            return DroneArrayType.Types.ORBIT.getBehavior();
        } else if (isPursuitArray()) {
            return DroneArrayType.Types.PURSUIT.getBehavior();
        } else if (isFormationArray()) {
            return DroneArrayType.Types.FORMATION.getBehavior();
        } else if (isGuardArray()) {
            return DroneArrayType.Types.GUARD.getBehavior();
        } else {
            return DroneArrayType.Types.STANDBY.getBehavior();
        }
    }

    public void setArrayType(DroneArrayType arrayType) {
        int index;
        if (arrayType.hasTag(DroneArrayType.Tags.PURSUIT)) {
            index = 1;
        } else if (arrayType.hasTag(DroneArrayType.Tags.STANDBY)) {
            index = 2;
        } else if (arrayType.hasTag(DroneArrayType.Tags.FORMATION)) {
            index = 3;
        } else if (arrayType.hasTag(DroneArrayType.Tags.GUARD)) {
            index = 4;
        } else {
            index = 0;
        }
        if (!level().isClientSide && this.entityData.get(DATA_ARRAY_TYPE) != index) syncFacingTarget(null);
        this.entityData.set(DATA_ARRAY_TYPE, index);
        if (this.droneConstruct != null) {
            this.droneConstruct.setArrayType(arrayType);
        }
        this.refreshDimensions();
    }

    // ===== 碰撞规则 =====

    /**
     * 防御无人机使用扩大的碰撞箱以拦截弹射物。
     * 在1.21.1中 getDimensions(Pose) 是 final 的，无法重写。
     * 通过重写 makeBoundingBox() 返回扩大的碰撞箱来实现防御无人机的弹射物拦截。
     */
    @Override
    protected AABB makeBoundingBox() {
        if (effectTags != null && isDefenseDrone()) {
            float width = 0.8f;
            float height = 4.0f;
            return AABB.ofSize(this.getEyePosition(), (double) width, (double) height, (double) width);
        }
        return super.makeBoundingBox();
    }

    // ===== 效果标签管理 =====

    public void addEffectTag(DroneEffectTag tag) {
        effectTags.add(tag);
        if (tag == DroneEffectTag.COMMANDER) {
            this.isCommander = true;
            this.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.GLOWING, Integer.MAX_VALUE, 0, false, false));
        }
        if (tag == DroneEffectTag.DEFENSE) {
            // 防御无人机关闭noPhysics以阻挡弹射物，移动改用传送
            this.noPhysics = false;
        }
        updateEffectData();
        applyAttributeModifiers();
        this.refreshDimensions();
    }

    public void removeEffectTag(DroneEffectTag tag) {
        effectTags.remove(tag);
        if (tag == DroneEffectTag.COMMANDER) {
            this.isCommander = false;
            this.removeEffect(net.minecraft.world.effect.MobEffects.GLOWING);
        }
        if (tag == DroneEffectTag.DEFENSE) {
            // 恢复noPhysics，无人机可穿透方块移动
            this.noPhysics = true;
        }
        updateEffectData();
        applyAttributeModifiers();
        this.refreshDimensions();
    }

    public boolean hasEffectTag(DroneEffectTag tag) {
        return effectTags.contains(tag);
    }

    public Set<DroneEffectTag> getEffectTags() {
        return new HashSet<>(effectTags);
    }

    private void updateEffectData() {
        int data = 0;
        if (effectTags.contains(DroneEffectTag.ASSAULT)) {
            data |= 1 << DroneEffectTag.ASSAULT.ordinal();
        }
        if (effectTags.contains(DroneEffectTag.DEFENSE)) {
            data |= 1 << DroneEffectTag.DEFENSE.ordinal();
        }
        if (effectTags.contains(DroneEffectTag.COMMANDER)) {
            data |= 1 << DroneEffectTag.COMMANDER.ordinal();
        }
        this.entityData.set(DATA_EFFECT_TAGS, data);
    }

    public boolean isAssaultDrone() {
        return hasEffectTag(DroneEffectTag.ASSAULT);
    }

    public boolean isDefenseDrone() {
        return hasEffectTag(DroneEffectTag.DEFENSE);
    }

    public boolean isCommanderDrone() {
        return hasEffectTag(DroneEffectTag.COMMANDER);
    }

    // ===== 引用与状态 =====

    public DroneConstruct getDroneConstruct() {
        return droneConstruct;
    }

    public boolean isExploding() {
        return this.entityData.get(DATA_EXPLODING);
    }

    public void setExploding(boolean exploding) {
        this.entityData.set(DATA_EXPLODING, exploding);
    }

    public double getExplosionSpeed() {
        return getPersistentData().getDouble(TAG_EXPLOSION_SPEED);
    }

    public void setExplosionSpeed(double speed) {
        getPersistentData().putDouble(TAG_EXPLOSION_SPEED, speed);
    }

    public int getExplosionTimer() {
        return getPersistentData().getInt(TAG_EXPLOSION_TIMER);
    }

    public void setExplosionTimer(int timer) {
        getPersistentData().putInt(TAG_EXPLOSION_TIMER, timer);
    }

    public Vec3 getLookDirection() {
        return this.calculateViewVector(this.getXRot(), this.getYRot());
    }

    // ===== 自爆 =====

    public void explodeAndRemove() {
        if (this.level().isClientSide) return;

        // 最终指令的自爆视为死亡判定，可以触发自毁装置
        if (SelfDestructBehavior.hasRequiredItems(this)) {
            SelfDestructBehavior.triggerSelfDestructExplosion(this);
        }

        float maxHealth = this.getMaxHealth();
        float speed = (float) getExplosionSpeed();
        float coefficient = Config.NEAR_DEATH_EXPLOSION_COEFFICIENT.get().floatValue();
        float damage = maxHealth * speed * coefficient;
        double radius = Config.NEAR_DEATH_EXPLOSION_RADIUS.get();

        Vec3 pos = this.position();

        Entity owner = this.getOwner();
        DamageSource damageSource;
        if (owner instanceof Player player) {
            damageSource = this.damageSources().explosion(this, player);
        } else {
            damageSource = this.damageSources().explosion(this, owner);
        }

        Player playerOwner = owner instanceof Player p ? p : null;

        SimulatedExplosion.execute(
                this.level(),
                pos,
                radius,
                damage,
                damageSource,
                entity -> entity != this && entity.isAlive()
                        && !(entity instanceof Player)
                        && entity instanceof net.minecraft.world.entity.Mob
                        && HostileTargetManager.shouldAttackPlayer(entity, playerOwner),
                false,
                playerOwner,
                -1.0,
                "simulated_explosion"
        );

        finishFinalDirective();
    }

    /** 有无爆炸都要清理注册、指挥官和构造体名额，不能再次进入死亡判定。 */
    public void finishFinalDirective() {
        if (this.level().isClientSide || isRemoved()) return;
        removeFromConstructManager();
        discard();
    }

    // ===== 抽象方法实现 =====

    @Override
    public String getConstructTypeId() {
        return DroneConstructTypes.DRONE;
    }

    @Override
    protected ConstructData createConstructDataForRegistration(ServerPlayer ownerPlayer) {
        DroneArrayType currentArrayType = ownerPlayer != null
                ? DroneArrayManager.getInstance().getPlayerArrayType(ownerPlayer)
                : DroneArrayType.Types.ORBIT;
        if (currentArrayType == null) {
            currentArrayType = DroneArrayType.Types.ORBIT;
        }
        DroneConstructData newData = new DroneConstructData(
                DroneConstructTypes.DRONE,
                this.getUUID(),
                this.getBaseMaxHealth(),
                currentArrayType);
        // 快照/注册数据必须携带实例键：实例化无人机退出待机时 restore 依赖它重建，缺失会被拒绝恢复
        newData.setInstanceKey(this.getInstanceKey());
        newData.setHasAssaultModule(this.hasEffectTag(DroneEffectTag.ASSAULT));
        newData.setHasDefenseModule(this.hasEffectTag(DroneEffectTag.DEFENSE));
        newData.setHasCommander(this.hasEffectTag(DroneEffectTag.COMMANDER));
        return newData;
    }

    @Override
    public Set<String> getInstanceTags() {
        Set<String> tags = super.getInstanceTags();
        if (this.droneConstruct != null) {
            tags.addAll(this.droneConstruct.getCurrentTags());
        }
        if (isAssaultDrone()) {
            tags.add("assault");
        }
        if (isDefenseDrone()) {
            tags.add("defense");
        }
        if (this.isCommander || isCommanderDrone()) {
            tags.add("commander");
        }
        return tags;
    }

    // ===== 类型特定 NBT 钩子 =====

    @Override
    protected void addTypeSpecificSaveData(CompoundTag tag) {
        tag.putInt("array_type", this.entityData.get(DATA_ARRAY_TYPE));
        tag.putInt("effects", this.entityData.get(DATA_EFFECT_TAGS));
        tag.putBoolean("is_exploding", isExploding());
        tag.putInt("drone_index", this.droneIndex);
        tag.putInt("total_drones", this.totalDrones);
        tag.putBoolean("is_left_side", this.isLeftSide);
        tag.putInt("side_index", this.sideIndex);
        tag.putInt("wing_index", this.wingIndex);
        tag.putBoolean("is_wing_end", this.isWingEndDrone);
        String key = getInstanceKey();
        if (key != null) {
            tag.putString("instance_key", key);
        }
    }

    @Override
    protected void readTypeSpecificSaveData(CompoundTag tag) {
        if (tag.contains("instance_key")) {
            setInstanceKey(tag.getString("instance_key"));
        }
        if (tag.contains("array_type")) {
            this.entityData.set(DATA_ARRAY_TYPE, tag.getInt("array_type"));
        }
        // 旧版只在行为数据中保存标记，读入后统一由 DATA_EXPLODING 同步。
        var data = getPersistentData();
        setExploding(tag.contains("is_exploding") ? tag.getBoolean("is_exploding") : data.getBoolean("NDEExploding"));
        data.remove("NDEExploding");
        if (tag.contains("effects")) {
            int effectData = tag.getInt("effects");
            effectTags.clear();
            for (DroneEffectTag effectTag : DroneEffectTag.values()) {
                if ((effectData & (1 << effectTag.ordinal())) != 0) {
                    effectTags.add(effectTag);
                }
            }
        }
        // 读档时同步值可能与上一次相同，此时不会触发 onSyncedDataUpdated。
        this.noPhysics = !isDefenseDrone();
        if (tag.contains("drone_index")) {
            this.droneIndex = tag.getInt("drone_index");
        }
        if (tag.contains("total_drones")) {
            this.totalDrones = tag.getInt("total_drones");
        }
        if (tag.contains("is_left_side")) {
            this.isLeftSide = tag.getBoolean("is_left_side");
        }
        if (tag.contains("side_index")) {
            this.sideIndex = tag.getInt("side_index");
        }
        if (tag.contains("wing_index")) {
            this.wingIndex = tag.getInt("wing_index");
        }
        if (tag.contains("is_wing_end")) {
            this.isWingEndDrone = tag.getBoolean("is_wing_end");
        }
        if (effectTags.contains(DroneEffectTag.COMMANDER)) {
            this.isCommander = true;
            this.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.GLOWING, Integer.MAX_VALUE, 0, false, false));
        }
    }

    @Override
    protected void onAttributesApplied() {
        updateEffectData();
        this.refreshDimensions();
    }

    @Override
    protected void onRemoveFromConstructManager() {
        CommanderManager.getInstance().onDroneRemoved(this);
    }

    // ===== 伤害与死亡（添加无人机特殊行为触发） =====

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean result = super.hurt(source, amount);
        if (isRemoved()) return result;
        if (result && this.getHealth() <= this.getMaxHealth() * 0.2f && this.getHealth() > 0) {
            triggerSpecialBehaviorsOnNearDeath(source);
        }
        if (result) {
            triggerSpecialBehaviorsOnDamageTaken(source, amount);
        }
        return result;
    }

    @Override
    public void die(DamageSource source) {
        if (tryPreventDeathBehaviors(source)) {
            return;
        }
        triggerSpecialBehaviorsOnDeath(source);
        super.die(source);
    }

    // ===== 特殊行为触发 =====

    private void tickSpecialBehaviors() {
        List<IDroneSpecialBehavior> behaviors = DroneSpecialBehaviorManager.getInstance().getApplicableBehaviors(this);
        for (IDroneSpecialBehavior behavior : behaviors) {
            behavior.onTick(this);
            if (isRemoved()) break;
        }
    }

    private void triggerSpecialBehaviorsOnDamageTaken(DamageSource source, float amount) {
        List<IDroneSpecialBehavior> behaviors = DroneSpecialBehaviorManager.getInstance().getApplicableBehaviors(this);
        for (IDroneSpecialBehavior behavior : behaviors) {
            behavior.onDamageTaken(this, source, amount);
        }
    }

    private void triggerSpecialBehaviorsOnNearDeath(DamageSource source) {
        List<IDroneSpecialBehavior> behaviors = DroneSpecialBehaviorManager.getInstance().getApplicableBehaviors(this);
        for (IDroneSpecialBehavior behavior : behaviors) {
            behavior.onNearDeath(this, source);
        }
    }

    private void triggerSpecialBehaviorsOnDeath(DamageSource source) {
        List<IDroneSpecialBehavior> behaviors = DroneSpecialBehaviorManager.getInstance().getApplicableBehaviors(this);
        for (IDroneSpecialBehavior behavior : behaviors) {
            behavior.onDeath(this, source);
        }
    }

    private boolean tryPreventDeathBehaviors(DamageSource source) {
        List<IDroneSpecialBehavior> behaviors = DroneSpecialBehaviorManager.getInstance().getApplicableBehaviors(this);
        behaviors.sort(Comparator.comparingInt(IDroneSpecialBehavior::getPriority));
        for (IDroneSpecialBehavior behavior : behaviors) {
            if (behavior.tryPreventDeath(this, source)) {
                return true;
            }
        }
        return false;
    }

    // ===== 主循环 =====

    /**
     * 每刻更新逻辑
     * 处理无人机的位置更新、朝向控制、攻击执行等核心逻辑
     */
    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide && !this.isExploding() && this.tickCount > 100 && this.tickCount % 20 == 0) {
            checkManagerRegistration();
        }

        tickSpecialBehaviors();
        if (isRemoved()) return;

        if (this.isExploding()) {
            tickIdleFade(false);
            return;
        }

        boolean idleOrbit = false;
        if (this.isNoGravity()) {
            this.setDeltaMovement(this.getDeltaMovement().multiply(0.98, 0.98, 0.98));
        }

        LivingEntity owner = this.getOwner();
        if (owner != null && owner.isAlive() && this.isAlive()) {
            if (!level().isClientSide && (isOrbitArray() || isGuardArray() || isFormationArray())) {
                long tick = level().getGameTime();
                if (slotTick != tick) DroneLayout.assign(owner, this, tick);
            }

            IDroneBehavior behavior = getBehavior();
            if (behavior != null) {
                // 更新位置
                behavior.updatePosition(this, owner, 0, 1.0f / 20.0f);

                // 根据阵列类型执行不同的朝向和攻击逻辑
                if (this.isPursuitArray()) {
                    if (behavior instanceof PursuitBehavior pursuit) {
                        tickPursuitFacingAndAttack(pursuit, owner);
                    }
                } else if (this.isFormationArray()) {
                    tickFormation(behavior, owner);
                } else if (this.isGuardArray()) {
                    faceOutwardFromOwner(owner);
                    if (!level().isClientSide && attackCooldown <= 0) {
                        LivingEntity target = behavior.nearestTarget(this, owner,
                                getEffectiveTargetRange(DroneArrayParams.SET_GUARD));
                        if (target != null) behavior.executeAttack(this, owner, target, true);
                    }
                } else if (isOrbitArray()) {
                    idleOrbit = tickOrbit(behavior, owner);
                } else {
                    if (isDefenseDrone()) faceOutwardFromOwner(owner);
                    else faceOwnerPerpendicular();
                }
            }
        }
        tickIdleFade(idleOrbit);
    }

    @Override
    protected LivingEntity followTarget() {
        if (getBehavior() instanceof PursuitBehavior pursuit) {
            var memory = pursuit.getTrackedTarget(this);
            if (memory != null && memory.attackable()) return memory.target();
        }
        return null;
    }

    @Override
    protected void recallToOwner(LivingEntity owner) {
        if (isExploding()) return;
        syncFacingTarget(null);
        if (getBehavior() instanceof PursuitBehavior pursuit) {
            pursuit.recallToOwner(this, owner);
            return;
        }
        teleportTo(owner.getX(), owner.getY() + 2.0D, owner.getZ());
        setDeltaMovement(Vec3.ZERO);
    }

    private void syncFacingTarget(@Nullable LivingEntity target) {
        int id = target == null ? NO_FACING_TARGET : target.getId();
        if (entityData.get(DATA_FACING_TARGET) != id) entityData.set(DATA_FACING_TARGET, id);
    }

    @Nullable
    private LivingEntity syncedFacingTarget() {
        int id = entityData.get(DATA_FACING_TARGET);
        return id != NO_FACING_TARGET && level().getEntity(id) instanceof LivingEntity target
                && target.isAlive() ? target : null;
    }

    private void tickFormation(IDroneBehavior behavior, LivingEntity owner) {
        if (level().isClientSide) {
            faceFormationDirection(owner, syncedFacingTarget());
            return;
        }
        // 视锥以默认朝向为准。只有翼根看冷却，其他成员只看传递令牌。
        faceFormationDirection(owner, null);
        boolean root = wingIndex == 0;
        LivingEntity target = null;
        long now = level().getGameTime();
        if (root ? attackCooldown <= 0 : relay.ready(now)) {
            target = behavior.nearestTarget(this, owner, getEffectiveTargetRange(DroneArrayParams.SET_FORMATION));
            if (target == null) {
                if (!root) relay.consume();
            } else if (HostileTargetManager.isMarkedBy(owner.getUUID(), target)
                    || distanceTo(target) <= getEffectiveAttackRange(DroneArrayParams.SET_FORMATION)) {
                faceFormationDirection(owner, target);
                FormationBehavior.performBeamAttack(this, target);
                if (!root) relay.consume();
                if (downstream != null) downstream.send(now, Config.FORMATION_ATTACK_PASS_DELAY.get());
            } else {
                // 有目标但尚未进入射程时，保留传递令牌。
                target = null;
            }
        }
        syncFacingTarget(target);
    }

    private boolean tickOrbit(IDroneBehavior behavior, LivingEntity owner) {
        LivingEntity target = level().isClientSide ? syncedFacingTarget()
                : behavior.nearestTarget(this, owner, getEffectiveTargetRange(DroneArrayParams.SET_ORBIT));
        if (isDefenseDrone()) faceOutwardFromOwner(owner);
        else if (target == null) faceOwnerPerpendicular();
        boolean canAttack = target != null && (HostileTargetManager.isMarkedBy(owner.getUUID(), target)
                || distanceTo(target) <= getEffectiveAttackRange(DroneArrayParams.SET_ORBIT));
        if (canAttack && !isDefenseDrone()) faceTarget(target);
        if (!level().isClientSide) {
            syncFacingTarget(target);
            if (canAttack && attackCooldown <= 0) behavior.executeAttack(this, owner, target, true);
        }
        return target == null;
    }

    private void tickPursuitFacingAndAttack(PursuitBehavior pursuit, LivingEntity owner) {
        if (this.level().isClientSide) {
            int targetId = this.entityData.get(DATA_FACING_TARGET);
            if (targetId == NO_FACING_TARGET) {
                faceOwnerDirection(owner);
            } else if (this.level().getEntity(targetId) instanceof LivingEntity target && target.isAlive()) {
                faceTargetWithInterpolation(target);
            }
            return;
        }

        PursuitBehavior.TargetMemory memory = pursuit.getTrackedTarget(this);
        if (memory == null) {
            syncFacingTarget(null);
            faceOwnerDirection(owner);
            return;
        }

        LivingEntity target = memory.target();
        syncFacingTarget(target);
        faceTargetWithInterpolation(target);
        if (memory.attackable()) {
            pursuit.executeAttack(this, owner, target, true);
        }
    }

    // ===== 无人机专用朝向方法 =====

    /**
     * 立即朝向目标（无插值）
     */
    private void faceTarget(LivingEntity target) {
        Vec3 dronePos = this.position();
        Vec3 targetPos = target.position().add(0, target.getEyeHeight() * 0.5, 0);

        double dx = targetPos.x - dronePos.x;
        double dy = targetPos.y - dronePos.y;
        double dz = targetPos.z - dronePos.z;

        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float targetPitch = -(float) (Math.atan2(dy, horizontalDistance) * (180.0 / Math.PI));

        this.setYRot(targetYaw);
        this.setXRot(targetPitch);
        this.setYHeadRot(targetYaw);
        this.yBodyRot = targetYaw;
        this.yHeadRot = targetYaw;
    }

    /**
     * 朝向与玩家连线的垂直方向（用于环绕阵列无目标时）
     */
    private void faceOwnerPerpendicular() {
        Entity owner = this.getOwner();
        if (owner == null) {
            return;
        }

        Vec3 dronePos = this.position();
        Vec3 ownerPos = owner.position();

        double dx = dronePos.x - ownerPos.x;
        double dz = dronePos.z - ownerPos.z;

        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.1) {
            return;
        }

        float perpendicularYaw = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI)) + 90.0f;

        this.setYRot(perpendicularYaw);
        this.setXRot(0);
        this.setYHeadRot(perpendicularYaw);
        this.yBodyRot = perpendicularYaw;
        this.yHeadRot = perpendicularYaw;
    }

    /**
     * 朝向远离玩家的方向（用于防御无人机）
     */
    private void faceOutwardFromOwner(LivingEntity owner) {
        Vec3 dronePos = this.position();
        Vec3 ownerPos = owner.position();

        double dx = dronePos.x - ownerPos.x;
        double dz = dronePos.z - ownerPos.z;

        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.1) {
            return;
        }

        float yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;

        this.setYRot(yaw);
        this.setXRot(0);
        this.setYHeadRot(yaw);
        this.yBodyRot = yaw;
        this.yHeadRot = yaw;
    }

    /**
     * 列队阵列朝向：基于玩家朝向延伸点，并可在30度范围内偏向目标
     */
    private void faceFormationDirection(LivingEntity owner, @Nullable LivingEntity target) {
        Vec3 ownerPos = owner.position();
        Vec3 dronePos = this.position();

        float ownerYaw = owner.getYRot();
        double yawRad = Math.toRadians(ownerYaw);
        Vec3 lookDir = new Vec3(
            Math.sin(yawRad),
            0,
            -Math.cos(yawRad)
        ).normalize();

        Vec3 extendedPos = ownerPos.add(lookDir.scale(-6));  //虽然是玩家身后6格.其实为了聚焦也是没有办法的事

        Vec3 toExtended = extendedPos.subtract(dronePos).normalize();
        float baseYaw = (float) Math.toDegrees(Math.atan2(toExtended.z, toExtended.x)) - 90f;

        if (target != null) {
            Vec3 toTarget = target.position().add(0, target.getEyeHeight() * 0.5, 0).subtract(dronePos).normalize();
            float targetYaw = (float) Math.toDegrees(Math.atan2(toTarget.z, toTarget.x)) - 90f;

            float yawDiff = targetYaw - baseYaw;
            while (yawDiff > 180) yawDiff -= 360;
            while (yawDiff < -180) yawDiff += 360;

            yawDiff = Math.max(-30f, Math.min(30f, yawDiff));
            baseYaw += yawDiff;
        }

        float pitch = owner.getXRot();

        this.setYRot(baseYaw);
        this.setXRot(pitch);
        this.setYHeadRot(baseYaw);
        this.yBodyRot = baseYaw;
        this.yHeadRot = baseYaw;
    }

    // ===== 属性注册 =====

    public static AttributeSupplier.Builder createAttributes() {
        // 注册时使用默认值，实际值由 applyAttributeModifiers() 从 Config 覆盖
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 5.0)
            .add(Attributes.FOLLOW_RANGE, 16.0)
            .add(Attributes.ATTACK_DAMAGE, 0.3);
    }

    // ===== 列队阵列相关 getter/setter =====

    public int getDroneIndex() {
        return this.droneIndex;
    }

    public void setDroneIndex(int index) {
        this.droneIndex = index;
    }

    public int getTotalDrones() {
        return this.totalDrones;
    }

    public void setTotalDrones(int total) {
        this.totalDrones = total;
    }

    public boolean isLeftSide() {
        return this.isLeftSide;
    }

    public void setLeftSide(boolean leftSide) {
        this.isLeftSide = leftSide;
    }

    public int getSideIndex() {
        return this.sideIndex;
    }

    public void setSideIndex(int index) {
        this.sideIndex = index;
    }

    public int getWingIndex() {
        return this.wingIndex;
    }

    public void setWingIndex(int index) {
        this.wingIndex = index;
    }

    public boolean isWingEndDrone() {
        return this.isWingEndDrone;
    }

    public void setWingEndDrone(boolean wingEnd) {
        this.isWingEndDrone = wingEnd;
    }

    public boolean isCommander() {
        return this.isCommander;
    }

    public void setCommander(boolean commander) {
        this.isCommander = commander;
    }

    @Override
    protected float getConstructDeathSoundPitch() {
        return isDefenseDrone() ? 0.94F : 1.04F;
    }

    @Override
    protected float getConstructDeathSoundVolume() {
        return 0.78F;
    }

    // ===== 开火攻击后坐动画事件（零额外网络包） =====

    /** 实体事件字节：无人机发动攻击（触发客户端后坐微震动画） */
    public static final byte EVENT_ATTACK = 62;

    private float clientLastAttackTick = -1000.0F;
    private boolean clientAttackAlternate = false;

    /** 服务端在发射子弹或光束时调用，通知客户端播放开火后坐动画 */
    public void triggerAttackAnimation() {
        if (!this.level().isClientSide) {
            this.level().broadcastEntityEvent(this, EVENT_ATTACK);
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
