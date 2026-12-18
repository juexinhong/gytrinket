package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.core.modifier.ModifierHelper;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** 只消除本模组移速乘区的视野变化，保留疾跑、飞行和拉弓等效果。 */
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class FovHandler {

    /** 由客户端 AttributeInstance 实现，缓存随属性实例一起释放。 */
    public interface SpeedCache {
        double gytrinket$fovMultiplier();
    }

    // 在常规监听器之前修正原版值，让整合包的固定视野、瞄准等逻辑继续接管结果。
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onComputeFovModifier(ComputeFovModifierEvent event) {
        Player player = event.getPlayer();
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double multiplier = ((SpeedCache) speed).gytrinket$fovMultiplier();
        if (multiplier == 1.0) {
            return;
        }
        float current = event.getNewFovModifier();
        float corrected = correctFov(multiplier, speed.getValue(), player.getAbilities().getWalkingSpeed(),
                event.getFovModifier(), current, Minecraft.getInstance().options.fovEffectScale().get());
        if (corrected != current) {
            event.setNewFovModifier(corrected);
        }
    }

    public static double calculateMultiplier(Iterable<AttributeModifier> modifiers) {
        // 1.21.1 同步完整资源 ID。只剔除本模组的总乘区，其他操作不能用除法还原。
        double multiplier = 1.0;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    && ModifierHelper.MOD_NAMESPACE.equals(modifier.id().getNamespace())) {
                multiplier *= 1.0 + modifier.amount();
            }
        }
        return multiplier > 0.0 && Double.isFinite(multiplier) ? multiplier : 1.0;
    }

    static float correctFov(double multiplier, double value, float walkingSpeed,
                            float raw, float current, double scale) {
        // 按 NeoForge 1.21.1 事件构造器的精度比较，避免覆盖已经修改过视野的同优先级监听器。
        if (multiplier == 1.0 || current != (float) Mth.lerp(scale, 1.0, raw) || scale == 0.0
                || walkingSpeed <= 0.0F || !Float.isFinite(walkingSpeed)) {
            return current;
        }

        // 原版速度因子为 (speed / walkingSpeed + 1) / 2，比值中 1/2 抵消。
        float withMod = (float) value / walkingSpeed + 1.0F;
        float withoutMod = (float) (value / multiplier) / walkingSpeed + 1.0F;
        float corrected = (float) Mth.lerp(scale, 1.0, raw / withMod * withoutMod);
        return Float.isFinite(corrected) ? corrected : current;
    }
}
