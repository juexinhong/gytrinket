package com.gytrinket.gytrinket.core.attack_mode.charged_attack;

import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import java.util.UUID;

/**
 * 充能攻击伤害处理
 * <p>
 * 1. 充能期间的攻击禁用由客户端 Mixin 从根源上阻止
 * 2. 充能释放后，近战攻击读取当前充能值获得伤害加成：最终伤害 = 原始伤害 × (1 + 充能值)
 * 3. 充能值按新星漂移 0.975/60fps 帧消退，自然服务于点射连发递减
 * 4. 仅作用于玩家直接近战伤害，排除弹射物、爆炸、火焰、魔法及本模组次级/斩杀伤害，
 *    避免释放消退尾声误增幅灼烧、点燃、斩杀、电能等非近战伤害
 * <p>
 * 注意：剑类物品的充能横扫已由 ChargedAttackSweepHandler.executeChargedSweepAttack 处理，
 * 此处仅处理非剑类物品的充能加成。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public class ChargedAttackDamageHandler {

    private ChargedAttackDamageHandler() {}

    /**
     * 判断伤害来源是否为可接受近战充能加成的玩家直接攻击
     */
    private static boolean isEligibleDirectMelee(DamageSource source, Player player) {
        if (source.getDirectEntity() != player) {
            return false;
        }
        // 排除本模组自定义次级伤害（斩杀、灼烧、点燃、虹吸、瞬时、最终伤害等）
        boolean isModCustomDamage = source.typeHolder().unwrapKey()
                .map(key -> ModDamageTypes.NAMESPACE.equals(key.location().getNamespace()))
                .orElse(false);
        if (isModCustomDamage) {
            return false;
        }
        // 排除爆炸、火焰、雷击、魔法、弹射物等非直接近战类型
        return !source.is(DamageTypeTags.IS_EXPLOSION)
                && !source.is(DamageTypeTags.IS_FIRE)
                && !source.is(DamageTypeTags.IS_LIGHTNING)
                && !source.is(DamageTypeTags.WITCH_RESISTANT_TO)
                && !source.is(DamageTypeTags.IS_PROJECTILE);
    }

    /**
     * 处理充能攻击的伤害加成
     * 释放后每次直接近战攻击按当前消退中的充能值获得乘算加成
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingHurt(LivingDamageEvent.Pre event) {
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof Player player)) {
            return;
        }

        // 仅作用于玩家直接近战攻击（自动排除箭矢、模组次级伤害、爆炸/火焰/魔法等）
        if (!isEligibleDirectMelee(source, player)) {
            return;
        }

        // 剑类的充能伤害由 executeChargedSweepAttack 全额处理，此处跳过以避免双重乘算
        if (ChargedAttackSweepHandler.isSwordItem(player.getMainHandItem())) {
            return;
        }

        UUID playerUUID = player.getUUID();

        if (!ChargedAttackManager.hasChargedAttack(player)) {
            return;
        }

        double chargeValue = ChargedAttackDamageTracker.getChargeValue(playerUUID);

        if (chargeValue <= 0) {
            return;
        }

        // 充能值乘算加成：最终伤害 = 原始伤害 * (1 + 充能值)
        // 注意：剑类的充能横扫已由executeChargedSweepAttack处理，此处仅处理非剑类充能加成；
        // 非剑类释放走原版攻击，原版自带成功命中扣1点耐久
        event.setNewDamage(event.getNewDamage() * (float) ChargedAttackManager.computeDamageMultiplier(chargeValue));
    }
}
