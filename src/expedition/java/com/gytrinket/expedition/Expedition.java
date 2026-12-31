package com.gytrinket.expedition;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import top.theillusivec4.curios.api.SlotTypeMessage;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.DeferredRegister;
import top.theillusivec4.curios.api.CuriosApi;

/** Survival rules for this pack. The observer is deliberately not a runtime dependency. */
@Mod(Expedition.ID)
public final class Expedition {
    public static final String ID = "expedition";
    private static final String PERSISTED = "PlayerPersisted";
    private static final String STARTER_FLAG = "expedition_starter_v1";
    private static final ResourceLocation STARTER = new ResourceLocation("gytrinket", "transformation_module");
    private static final CreativeModeTab EXPEDITION_TAB = new CreativeModeTab(ID) {
        @Override public ItemStack makeIcon() { return new ItemStack(TEMPERED_FRAME.get()); }
    };

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
    public static final RegistryObject<Item> TEMPERED_FRAME = ITEMS.register("tempered_frame", () -> new Item(new Item.Properties().tab(EXPEDITION_TAB)));
    public static final RegistryObject<Item> CONDUCTIVE_CORE = ITEMS.register("conductive_core", () -> new Item(new Item.Properties().tab(EXPEDITION_TAB)));
    public static final RegistryObject<Item> TIDAL_CAPACITOR = ITEMS.register("tidal_capacitor", () -> new Item(new Item.Properties().tab(EXPEDITION_TAB)));
    public static final RegistryObject<Item> INFERNAL_CAPACITOR = ITEMS.register("infernal_capacitor", () -> new Item(new Item.Properties().tab(EXPEDITION_TAB)));

    private static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.DoubleValue VULNERABILITY;
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        VULNERABILITY = builder.comment("Independent incoming health-damage bonus. 1.0 means +100%, hence x2.",
                "The core applies this after shields, and excludes its internal final-damage replay to avoid doubling twice.")
                .defineInRange("playerVulnerabilityBonus", 1.0, 0.0, 10.0);
        SPEC = builder.build();
    }

    public Expedition() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus);
        bus.addListener(this::registerShieldSlot);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, SPEC, "expedition-common.toml");
        MinecraftForge.EVENT_BUS.addListener(this::onTick);
        MinecraftForge.EVENT_BUS.addListener(this::onClone);
        MinecraftForge.EVENT_BUS.addListener(this::onLogin);
    }

    private void registerShieldSlot(InterModEnqueueEvent event) {
        InterModComms.sendTo("curios", SlotTypeMessage.REGISTER_TYPE,
                () -> new SlotTypeMessage.Builder("shield").size(1)
                        .icon(new ResourceLocation("gytrinket", "item/shield_gy")).build());
    }

    private void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) applyVulnerability(player);
    }

    private static void applyVulnerability(ServerPlayer player) {
        AttributeManager.setDynamicAttribute(player.getUUID(), ID, "player_damage_reduction", VULNERABILITY.get());
    }

    private void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        // First attempt after equipment is available, then retry once per second.
        if (player.tickCount != 5 && player.tickCount % 20 != 0) return;
        applyVulnerability(player);
        CompoundTag persisted = player.getPersistentData().getCompound(PERSISTED);
        if (persisted.getBoolean(STARTER_FLAG) || !player.isAlive() || player.tickCount < 5) return;
        var inventory = CuriosApi.getCuriosHelper().getCuriosHandler(player).resolve();
        if (inventory.isEmpty() || !inventory.get().getCurios().containsKey("shield")) return;
        var stacks = inventory.get().getCurios().get("shield").getStacks();
        if (stacks.getSlots() == 0) return;
        ItemStack gift = new ItemStack(ForgeRegistries.ITEMS.getValue(STARTER));
        if (gift.isEmpty()) return;
        gift.getOrCreateTag().putBoolean("ExpeditionSingle", true);
        ItemStack remainder = stacks.insertItem(0, gift, false);
        if (!remainder.isEmpty() && !player.getInventory().add(remainder)) player.drop(remainder, false);
        persisted.putBoolean(STARTER_FLAG, true);
        player.getPersistentData().put(PERSISTED, persisted);
        player.sendSystemMessage(Component.translatable("expedition.starter_equipped"));
    }

    private void onClone(PlayerEvent.Clone event) {
        CompoundTag original = event.getOriginal().getPersistentData().getCompound(PERSISTED);
        if (!original.getBoolean(STARTER_FLAG)) return;
        CompoundTag persisted = event.getEntity().getPersistentData().getCompound(PERSISTED);
        persisted.putBoolean(STARTER_FLAG, true);
        event.getEntity().getPersistentData().put(PERSISTED, persisted);
    }
}
