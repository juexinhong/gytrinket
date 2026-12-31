package com.gytrinket.gytrinket.core.damage;

import com.gytrinket.gytrinket.core.attack_mode.ExecuteToggleManager;
import com.gytrinket.gytrinket.core.burn.BurnManager;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.ignite.IgniteManager;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.shared.combat.ExecuteDamage;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * 只在死亡结算时将本模组的次级伤害归属玩家，非致死伤害仍沿用原攻击者。
 * 换源必须在 NeoForge 发布死亡事件前完成。取消死亡再回血补刀会让独立血量的
 * Boss 拒绝受伤，也会让已锁定最终死亡的多节 Boss 改走体节掉落。
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class ExecuteDamageHandler {

    private ExecuteDamageHandler() {}

    public static DamageSource deathSource(LivingEntity target, DamageSource source) {
        return ExecuteDamage.deathSource(target, source, (original, victim) -> {
            if (!isModDamage(original, victim)) {
                return null;
            }
            Player owner = resolveAttributionPlayer(original, victim);
            return ExecuteToggleManager.isExecuteEnabled(owner) ? owner : null;
        });
    }

    // 让免死、转阶段等监听器先处理。原版结算战利品、经验和统计还会读取玩家击杀记录。
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        DamageSource source = event.getSource();
        if (!event.getEntity().level().isClientSide && source.is(ModDamageTypes.EXECUTE_DAMAGE)
                && source.getEntity() instanceof Player owner) {
            ((ExecuteDamage.KillCredit) event.getEntity()).gytrinket$creditExecution(owner);
        }
    }

    /**
     * 白名单资格判定：该次伤害是否属于本模组自定义伤害体系。
     * <p>
     * 仅本模组伤害体系才允许进入斩杀判定与换源，玩家近战/原版生物攻击等
     * 一律不参与。判定途径：
     * <ol>
     *   <li>伤害类型属于 gytrinket 命名空间（无人机子弹/蜂群/虹吸/灼烧/点燃/
     *       最终伤害等全部自定义类型）</li>
     *   <li>伤害源直接实体是本模组构造体（构造体近战使用原版 mob_attack 类型）</li>
     *   <li>{@link DamageAttributionWindow} 施加期窗口标记（模拟爆炸等施加时
     *       使用原版 explosion 类型，由窗口标记识别；窗口以 try/finally 紧密
     *       包裹 hurt()，存在即代表本次伤害为本模组施加）</li>
     *   <li>灼烧施加中的 magic 半份（原版 magic 类型，由 {@link BurnManager}
     *       施加中标记识别）</li>
     * </ol>
     */
    private static boolean isModDamage(DamageSource source, LivingEntity target) {
        ResourceKey<DamageType> damageType = source.typeHolder().unwrapKey().orElse(null);
        if (damageType != null
                && ModDamageTypes.NAMESPACE.equals(damageType.location().getNamespace())) {
            return true;
        }
        if (source.getEntity() instanceof AbstractConstructEntity) {
            return true;
        }
        // 归属窗口只认窗口登记的那一次施加（按伤害源实例比对），
        // 嵌套进来的其他模组伤害不会被误判为本模组伤害
        if (DamageAttributionWindow.get(target, source) != null) {
            return true;
        }
        // 灼烧 magic 半份：同样按伤害源实例比对
        return BurnManager.isBurnApplying(target, source);
    }

    /**
     * 根据伤害来源解析应归属的玩家（仅白名单资格通过后调用），
     * 无法归属时返回 null
     */
    private static Player resolveAttributionPlayer(DamageSource source, LivingEntity target) {
        // 施加期窗口标记优先（模拟爆炸/能量波/虹吸等施加时不带攻击者的伤害），
        // 仅认窗口登记的那一次施加（按伤害源实例比对）
        Player windowed = DamageAttributionWindow.get(target, source);
        if (windowed != null) {
            return windowed;
        }

        ResourceKey<DamageType> damageType = source.typeHolder().unwrapKey().orElse(null);
        if (damageType == null) {
            return null;
        }

        if (damageType == ModDamageTypes.BURN_DAMAGE || BurnManager.isBurnApplying(target, source)) {
            // 灼烧（两段式：灼烧伤害源半份 + 施加窗口内的 magic 半份）
            return toPlayer(BurnManager.getCurrentBurnInitiator(target));
        }

        if (damageType == ModDamageTypes.ON_FIRE_DAMAGE) {
            // 点燃
            return toPlayer(IgniteManager.getCurrentIgniteInitiator(target));
        }

        // 伤害源直接实体是本模组构造体（无人机子弹/光束的无人机本体、
        // 蜂群、僚机、守卫代理等）→ 归属其拥有者
        if (source.getEntity() instanceof AbstractConstructEntity construct
                && construct.getOwner() instanceof Player player) {
            return player;
        }

        // 其余本模组类型（最终伤害/瞬时伤害等）未携带可归属实体 → 无法归属
        return null;
    }

    /**
     * 将归属者解析为玩家：玩家直接返回，构造体取其拥有者
     */
    private static Player toPlayer(Entity initiator) {
        if (initiator instanceof Player player) {
            return player;
        }
        if (initiator instanceof AbstractConstructEntity construct
                && construct.getOwner() instanceof Player player) {
            return player;
        }
        return null;
    }
}
