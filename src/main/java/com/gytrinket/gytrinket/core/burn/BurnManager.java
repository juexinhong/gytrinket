package com.gytrinket.gytrinket.core.burn;

import net.minecraft.world.damagesource.DamageSource;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.modifier.player.knockback.KnockbackManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID)
public class BurnManager {

    private static final int DEFAULT_BURN_DURATION = 20;
    private static final float MIN_BURN_DAMAGE = 1f;

    private static final Map<UUID, BurnData> ENTITY_BURN_DATA = new HashMap<>();
    private static final Map<String, Long> BURN_COOLDOWN = new HashMap<>();
    private static final long BURN_COOLDOWN_TICKS = 5;
    private static long lastProcessedTick = -1;
    /**
     * 两段式灼烧伤害施加中窗口（目标UUID -> 本次施加的 magic 伤害源），
     * 供斩杀识别 magic 半份属于灼烧。与 {@link
     * com.gytrinket.gytrinket.core.damage.DamageAttributionWindow} 同理绑定伤害源：
     * 只认本次施加使用的那个伤害源实例，避免把嵌套进来的其他模组 magic 伤害
     * 误判成本模组伤害。
     * <p>
     * 注意 1.19.2 的 magic 是共享常量 {@link DamageSource#MAGIC}，此处的实例比对
     * 等价于"施加窗口内命中 MAGIC"，与旧实现一致（1.20.1+/1.21.1 每次生成新实例，
     * 可比对到具体的这一次施加）。
     */
    private static final Map<UUID, DamageSource> BURN_APPLYING = new HashMap<>();

    private static String getCooldownKey(UUID targetUUID, String sourceName) {
        return targetUUID.toString() + "_" + sourceName;
    }

    public static BurnData getOrCreateBurnData(LivingEntity entity) {
        return ENTITY_BURN_DATA.computeIfAbsent(
            entity.getUUID(),
            uuid -> new BurnData(entity, DEFAULT_BURN_DURATION)
        );
    }

    public static BurnData getBurnData(LivingEntity entity) {
        return ENTITY_BURN_DATA.get(entity.getUUID());
    }

    public static boolean isBurning(LivingEntity entity) {
        BurnData data = getBurnData(entity);
        return data != null && data.isBurning();
    }

    public static void applyBurnCharge(LivingEntity target, float chargeRate, IBurnSource source) {
        if (target == null || target.isDeadOrDying()) {
            return;
        }

        UUID targetUUID = target.getUUID();
        String sourceName = source.getName();
        String cooldownKey = getCooldownKey(targetUUID, sourceName);

        if (isOnCooldown(cooldownKey)) {
            return;
        }

        long currentTick = target.getLevel().getGameTime();
        BurnData burnData = getOrCreateBurnData(target);

        burnData.addCharge(chargeRate, source, currentTick);

        setCooldown(cooldownKey);
    }

    /** 将一次命中的全部充能交给灼烧累加器，跳过普通灼烧的 5 刻施加冷却。 */
    public static void applyBurnChargeImmediate(LivingEntity target, float chargeAmount, IBurnSource source) {
        if (target == null || target.isDeadOrDying() || chargeAmount <= 0f) {
            return;
        }

        long currentTick = target.getLevel().getGameTime();
        BurnData burnData = getOrCreateBurnData(target);
        burnData.addCharge(chargeAmount, source, currentTick);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        long currentTick = event.getServer().getLevel(net.minecraft.world.level.Level.OVERWORLD).getGameTime();

        if (currentTick == lastProcessedTick) {
            return;
        }
        lastProcessedTick = currentTick;

        if (ENTITY_BURN_DATA.isEmpty()) return;
        for (UUID uuid : ENTITY_BURN_DATA.keySet().toArray(UUID[]::new)) {
            BurnData burnData = ENTITY_BURN_DATA.get(uuid);
            if (burnData == null) {
                continue;
            }

            LivingEntity target = burnData.getTarget();

            if (target == null || !target.isAlive()) {
                removeBurnData(uuid);
                continue;
            }

            processBurnTick(uuid, currentTick);
        }
    }

    private static void processBurnTick(UUID targetUUID, long currentTick) {
        BurnData burnData = ENTITY_BURN_DATA.get(targetUUID);
        if (burnData == null || !burnData.isBurning()) {
            return;
        }

        LivingEntity target = burnData.getTarget();
        if (target == null || !target.isAlive()) {
            removeBurnData(targetUUID);
            return;
        }

        if (burnData.isComplete(currentTick)) {
            completeBurn(burnData, target);
            return;
        }
    }

    private static void completeBurn(BurnData burnData, LivingEntity target) {
        float finalDamage = burnData.damageAtExpiry(MIN_BURN_DAMAGE);

        // 施加时不带攻击者（避免非致死时触发仇恨）：
        // 仅在死亡结算时由 ExecuteDamageHandler 将击杀归属玩家。
        try {
            if (finalDamage > 0) applyBurnDamage(target, finalDamage);
        } finally {
            burnData.reset();
            ENTITY_BURN_DATA.remove(target.getUUID(), burnData);
        }
    }

    private static void applyBurnDamage(LivingEntity target, float damage) {
        if (target.getLevel().isClientSide) {
            return;
        }

        float halfDamage = damage / 2f;

        // 两段式伤害（灼烧伤害源半份 + magic 半份）施加期间打标记，
        // 供 ExecuteDamageHandler 识别 magic 半份属于灼烧并解析归属。
        // 登记本次使用的 magic 伤害源，嵌套进来的其他 magic 伤害不会被认成灼烧
        DamageSource magicSource = DamageSource.MAGIC;
        BURN_APPLYING.put(target.getUUID(), magicSource);
        try {
            KnockbackManager.withoutKnockback(target.getUUID(), () -> {
                target.invulnerableTime = 0;
                target.hurt(ModDamageTypes.getBurnDamageSource(target.getLevel(), null), halfDamage);

                target.invulnerableTime = 0;
                target.hurt(magicSource, halfDamage);
            });
        } finally {
            BURN_APPLYING.remove(target.getUUID());
        }

        spawnBurnParticles(target);
    }

    /**
     * 该伤害源是否正是本模组灼烧施加中的 magic 半份
     * （两段式施加窗口，供斩杀识别；按伤害源比对）
     */
    public static boolean isBurnApplying(LivingEntity target, DamageSource source) {
        return BURN_APPLYING.get(target.getUUID()) == source;
    }

    /**
     * 获取当前灼烧的归属发起者（贡献最多的灼烧源，供斩杀解析归属）
     */
    public static Entity getCurrentBurnInitiator(LivingEntity target) {
        BurnData burnData = getBurnData(target);
        return burnData != null ? burnData.getPrimaryInitiator() : null;
    }

    @SuppressWarnings("resource")
    private static void spawnBurnParticles(LivingEntity target) {
        ServerLevel serverLevel = (ServerLevel) target.getLevel();
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() / 2.0;
        double z = target.getZ();

        serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, x, y, z, 20, 0.5, 0.5, 0.5, 0.05);
        serverLevel.sendParticles(ParticleTypes.FLAME, x, y, z, 5, 0.3, 0.3, 0.3, 0.1);
        serverLevel.sendParticles(ParticleTypes.LAVA, x, y, z, 3, 0.2, 0.2, 0.2, 0.05);
        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 5, 0.5, 0.5, 0.5, 0.05);
    }

    private static void setCooldown(String cooldownKey) {
        BURN_COOLDOWN.put(cooldownKey, System.currentTimeMillis());
    }

    private static boolean isOnCooldown(String cooldownKey) {
        Long lastTime = BURN_COOLDOWN.get(cooldownKey);
        if (lastTime == null) {
            return false;
        }
        if (System.currentTimeMillis() - lastTime > BURN_COOLDOWN_TICKS) {
            BURN_COOLDOWN.remove(cooldownKey);
            return false;
        }
        return true;
    }

    public static void removeBurnData(UUID targetUUID) {
        ENTITY_BURN_DATA.remove(targetUUID);
    }

    public static void clearAllBurnData() {
        ENTITY_BURN_DATA.clear();
        BURN_COOLDOWN.clear();
    }

    public static void clearBurn(LivingEntity entity) {
        if (entity != null) {
            removeBurnData(entity.getUUID());
        }
    }
}