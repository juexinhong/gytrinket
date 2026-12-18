package com.gytrinket.gytrinket.core.entity.construct;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraftforge.event.entity.EntityAttributeModificationEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Map;
import java.util.WeakHashMap;

/** 本版本没有原版 SCALE，用同步属性驱动模型、碰撞箱和视线高度。 */
@Mod.EventBusSubscriber(modid = "gytrinket")
public final class OwnedMobScale {
    private static final DeferredRegister<Attribute> ATTRIBUTES =
            DeferredRegister.create(ForgeRegistries.ATTRIBUTES, "gytrinket");
    static final RegistryObject<Attribute> SCALE = ATTRIBUTES.register("owned_mob_scale",
            () -> new RangedAttribute("attribute.name.gytrinket.owned_mob_scale", 1.0, 0.0625, 16.0).setSyncable(true));
    private static final Map<LivingEntity, Float> CLIENT_SCALES = new WeakHashMap<>();

    private OwnedMobScale() {}

    public static void register(IEventBus bus) {
        ATTRIBUTES.register(bus);
        bus.addListener(OwnedMobScale::addAttribute);
    }

    private static void addAttribute(EntityAttributeModificationEvent event) {
        // 注册阶段 EntityType 不提供生物实现类，归属判断放在实例上。
        for (var type : event.getTypes()) event.add(type, SCALE.get());
    }

    static boolean supports(LivingEntity mob) {
        return !(mob instanceof IConstructEntity) && (mob instanceof OwnableEntity || mob instanceof AbstractHorse);
    }

    public static float get(LivingEntity mob) {
        // Entity 构造阶段也会派发 Size，此时 LivingEntity 尚未初始化属性表。
        if (!supports(mob) || mob.getAttributes() == null || !SCALE.isPresent()
                || !mob.getAttributes().hasAttribute(SCALE.get())) return 1.0F;
        return (float) mob.getAttributeValue(SCALE.get());
    }

    static void updateClientDimensions(LivingEntity mob) {
        float scale = get(mob);
        if (scale == CLIENT_SCALES.getOrDefault(mob, 1.0F)) return;
        if (scale == 1.0F) CLIENT_SCALES.remove(mob);
        else CLIENT_SCALES.put(mob, scale);
        mob.refreshDimensions();
    }

    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof LivingEntity mob)) return;
        float scale = get(mob);
        if (scale != 1.0F) {
            event.setNewSize(event.getNewSize().scale(scale));
            event.setNewEyeHeight(event.getNewEyeHeight() * scale);
        }
    }
}
