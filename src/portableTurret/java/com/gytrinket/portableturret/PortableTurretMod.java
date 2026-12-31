package com.gytrinket.portableturret;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(PortableTurretMod.MODID)
public final class PortableTurretMod {
    public static final String MODID = "portable_turret";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MODID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, MODID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, MODID);

    public static final DeferredItem<PortableTurretPackItem> PORTABLE_TURRET_PACK =
            ITEMS.registerItem("portable_turret_pack", PortableTurretPackItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> EMPTY_PORTABLE_TURRET_PACK =
            ITEMS.registerItem("empty_portable_turret_pack", TurretItem::new, new Item.Properties().stacksTo(16));
    public static final DeferredItem<Item> TURRET_WAR_MACHINE_MODULE = ITEMS.registerItem("turret_war_machine_module", TurretItem::new);
    public static final DeferredItem<Item> TURRET_POINT_DEFENSE_MODULE = ITEMS.registerItem("turret_point_defense_module", TurretItem::new);
    public static final DeferredItem<Item> TURRET_COUNTER_ARTILLERY_MODULE = ITEMS.registerItem("turret_counter_artillery_module", TurretItem::new);
    public static final DeferredItem<Item> TURRET_PART = ITEMS.registerSimpleItem("turret_part");
    private static final DeferredItem<Item> TURRET_WAR_MACHINE_PART = ITEMS.registerSimpleItem("turret_war_machine_part");
    private static final DeferredItem<Item> TURRET_POINT_DEFENSE_PART = ITEMS.registerSimpleItem("turret_point_defense_part");
    private static final DeferredItem<Item> TURRET_COUNTER_ARTILLERY_PART = ITEMS.registerSimpleItem("turret_counter_artillery_part");
    private static final DeferredItem<Item> CONSTRUCT_FRAME = ITEMS.registerSimpleItem("construct_frame");

    public static final DeferredHolder<EntityType<?>, EntityType<PortableTurret>> TURRET = ENTITIES.register("turret",
            () -> EntityType.Builder.of(PortableTurret::new, MobCategory.MISC)
                    .sized(2.2F, 0.85F).clientTrackingRange(8).updateInterval(2).build(id("turret").toString()));
    public static final DeferredHolder<EntityType<?>, EntityType<TurretBullet>> BULLET = ENTITIES.register("turret_bullet",
            () -> EntityType.Builder.<TurretBullet>of(TurretBullet::new, MobCategory.MISC)
                    .sized(0.3F, 0.3F).clientTrackingRange(64).updateInterval(1).fireImmune().build(id("turret_bullet").toString()));
    public static final DeferredHolder<EntityType<?>, EntityType<TurretMissileEntity>> MISSILE = ENTITIES.register("turret_missile",
            () -> EntityType.Builder.<TurretMissileEntity>of(TurretMissileEntity::new, MobCategory.MISC)
                    .sized(0.32F, 0.32F).clientTrackingRange(64).updateInterval(1).fireImmune().build(id("turret_missile").toString()));

    public static final DeferredHolder<RecipeSerializer<?>, PortableTurretRepairRecipe.Serializer> PORTABLE_TURRET_REPAIR =
            RECIPES.register("portable_turret_repair", PortableTurretRepairRecipe.Serializer::new);

    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_SHOOT = sound("turret_shoot");
    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_RELOAD = sound("turret_reload");
    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_MISSILE_VOLLEY = sound("turret_missile_volley");
    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_MISSILE_LAUNCH = sound("turret_missile_launch");

    static {
        TABS.register("portable_turret", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.portable_turret"))
                .icon(() -> new ItemStack(PORTABLE_TURRET_PACK.get()))
                .displayItems((parameters, output) -> {
                    output.accept(PORTABLE_TURRET_PACK.get());
                    output.accept(EMPTY_PORTABLE_TURRET_PACK.get());
                    output.accept(TURRET_WAR_MACHINE_MODULE.get());
                    output.accept(TURRET_POINT_DEFENSE_MODULE.get());
                    output.accept(TURRET_COUNTER_ARTILLERY_MODULE.get());
                    output.accept(TURRET_PART.get());
                    output.accept(TURRET_WAR_MACHINE_PART.get());
                    output.accept(TURRET_POINT_DEFENSE_PART.get());
                    output.accept(TURRET_COUNTER_ARTILLERY_PART.get());
                    output.accept(CONSTRUCT_FRAME.get());
                }).build());
    }

    public PortableTurretMod(IEventBus bus) {
        ITEMS.register(bus);
        ENTITIES.register(bus);
        SOUNDS.register(bus);
        TABS.register(bus);
        RECIPES.register(bus);
        bus.addListener(PortableTurretMod::registerAttributes);
        bus.addListener(ProjectileScalePayload::register);
        bus.addListener(SimulatedExplosionFXPayload::register);
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String path) {
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(id(path)));
    }

    private static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(TURRET.get(), PortableTurret.createAttributes().build());
    }
}
