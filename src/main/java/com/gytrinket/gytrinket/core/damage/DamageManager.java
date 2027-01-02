package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.core.attack_mode.electric_discharge.InfuseManager;
import com.gytrinket.gytrinket.core.attack_mode.GrudgeManager;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

@EventBusSubscriber(modid = gytrinket.MODID)
public class DamageManager {

    private static boolean initialized = false;

    private DamageManager() {}

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        DamageHandlerChain.getInstance().registerHandler(new ArcBarrierHandler());
        DamageHandlerChain.getInstance().registerHandler(new ReshapingDamageHandler());
        DamageHandlerChain.getInstance().registerHandler(new BarrierHandler());
        DamageHandlerChain.getInstance().registerHandler(new BinaryProtocolHandler());
        DamageHandlerChain.getInstance().registerHandler(new AdaptiveArmorHandler());
        DamageHandlerChain.getInstance().registerHandler(new DamageNotificationHandler());
        DamageHandlerChain.getInstance().registerHandler(new ShieldDamageReductionHandler());
        DamageHandlerChain.getInstance().registerHandler(new ShieldSelfDamageReductionHandler());
        DamageHandlerChain.getInstance().registerHandler(new ReflectDamageHandler());
        DamageHandlerChain.getInstance().registerHandler(new ShieldParticleHandler());
        DamageHandlerChain.getInstance().registerHandler(new ShieldHandler());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingAttack(LivingIncomingDamageEvent event) {
        if (event.isCanceled()) {
            return;
        }

        LivingEntity attackedEntity = event.getEntity();
        DamageSource source = event.getSource();

        // 【免疫跳过】护盾事件链的介入点早于（或可能早于）原版全部免疫检查：
        // 玩家免疫该伤害时原版本会拒绝该伤害，但护盾在事件阶段介入会白白消耗护盾值。
        // 此处按原版 hurt() 顺序复现事件之后的全部免疫分支：
        //   isInvulnerableTo（实体类型火免/摔落/冰冻/凋零标签免疫、创造无敌）
        //   → 创造模式（Player.hurt: getAbilities().invulnerable）
        //   → isDeadOrDying → 火焰标签伤害 + 抗火药水（原版此条内联在 hurt() 中，无 API）
        // 免疫时整条伤害处理链不介入（不消耗护盾、不触发受击延长冷却/反射/音效）。
        if (attackedEntity.isInvulnerableTo(source)
            || (attackedEntity instanceof Player creativePlayer
                && creativePlayer.getAbilities().invulnerable
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))
            || attackedEntity.isDeadOrDying()
            || (source.is(DamageTypeTags.IS_FIRE) && attackedEntity.hasEffect(MobEffects.FIRE_RESISTANCE))) {
            return;
        }

        var damageTypeKey = source.typeHolder().unwrapKey();
        if (bypassesShieldChain(damageTypeKey.orElse(null))) {
            // FINAL_DAMAGE：已按护盾链处理完毕的最终伤害，不再重复介入
            // 斩杀归属源只用于死亡结算，不参与护盾链。
            // CONSTRUCT_SELF_DAMAGE：构造体自伤（如炮台持续流失、炉心融解）不可被护盾阻挡或削减
            return;
        }

        if (!(event.getAmount() > 0) || !Float.isFinite(event.getAmount())) {
            return;
        }

        boolean isShieldSelfDamage = damageTypeKey.map(type ->
            type == ModDamageTypes.SHIELD_SELF_DAMAGE || type == ModDamageTypes.PROTOCOL_SHIELD_SELF_DAMAGE
        ).orElse(false);

        Player shieldOwner = null;

        if (attackedEntity instanceof Player player) {
            shieldOwner = player;
        } else if (!isShieldSelfDamage) {
            UUID ownerUUID = ShieldTransferManager.getShieldOwnerUUID(attackedEntity);
            if (ownerUUID != null) {
                shieldOwner = ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(ownerUUID);
            }
        }

        if (shieldOwner == null) {
            return;
        }

        @Nullable LivingEntity attacker = source.getEntity() instanceof LivingEntity ? (LivingEntity) source.getEntity() : null;

        Entity directEntity = source.getDirectEntity();
        if (directEntity instanceof Projectile projectile && !isShieldSelfDamage) {
            ShieldTypeManager.recordProjectileForReflect(shieldOwner, projectile);
        }

        // 同一 Incoming 事件在 HIGHEST 已包含武器专项和灌注。这里只预览 LOWEST 的全局倍率。
        // 未拦截时不改写事件，过穿转发的 FINAL_DAMAGE 也不会再获得增伤。
        float originalDamage = OutgoingDamage.global(attackedEntity, source, event.getAmount());
        if (originalDamage <= 0) {
            event.setCanceled(true);
            return;
        }
        DamageContext context = new DamageContext(source, attacker, attackedEntity, shieldOwner, originalDamage);
        DamageHandlerChain.getInstance().process(context);
        // 完全格挡或过穿转发不会再以原始伤害源进入常规命中事件。
        if (context.getShieldDamageTaken() > 0) InfuseManager.onHit(attackedEntity, source);

        double overflowHealthDamage = 0.0;
        if (context.isCanceled()) {
            event.setCanceled(true);
        } else if (context.getCurrentDamage() != originalDamage) {
            if (shouldPreventFinalDamageConversion(attackedEntity, source)) {
                return;
            }

            event.setCanceled(true);
            float finalDamage = context.getCurrentDamage();
            if (finalDamage > 0) {
                float previousHealth = attackedEntity.getHealth();
                attackedEntity.hurt(ModDamageTypes.getFinalDamageSource(
                    attackedEntity.level(),
                    directEntity,
                    attacker
                ), finalDamage);
                if (attackedEntity == shieldOwner) {
                    overflowHealthDamage = Math.max(0.0, previousHealth - attackedEntity.getHealth());
                }
            }
        }

        if (!context.isProtocolSelfDamage()) {
            // 同一击的护盾、协议分流和过穿合计一次，直接命中的最低叠层也只计算一次。
            double damageTaken = context.getShieldDamageTaken() + context.getProtocolHealthDamageTaken()
                    + overflowHealthDamage;
            AdaptiveArmorManager.getInstance().recordDamage(shieldOwner, source, damageTaken);
            GrudgeManager.recordDamageTaken(shieldOwner, damageTaken);
        }
    }

    /**
     * 判断伤害类型是否必须绕过整条护盾伤害处理链。
     */
    public static boolean bypassesShieldChain(@Nullable ResourceKey<DamageType> damageTypeKey) {
        return damageTypeKey == ModDamageTypes.FINAL_DAMAGE
                || damageTypeKey == ModDamageTypes.EXECUTE_DAMAGE
                || damageTypeKey == ModDamageTypes.CONSTRUCT_SELF_DAMAGE;
    }

    private static boolean shouldPreventFinalDamageConversion(LivingEntity attackedEntity, DamageSource source) {
        var damageTypeKey = source.typeHolder().unwrapKey().orElse(null);
        if (damageTypeKey == ModDamageTypes.PLAYER_SELF_DAMAGE ||
            damageTypeKey == ModDamageTypes.PROTOCOL_PLAYER_SELF_DAMAGE) {
            return true;
        }

        if (!(attackedEntity instanceof Player player)) {
            return false;
        }

        if (ShieldManager.getCurrentShield(player.getUUID()) <= 0) {
            return false;
        }

        if (!ShieldTransferManager.shouldProtectPlayer(player)) {
            return true;
        }

        return false;
    }
}
