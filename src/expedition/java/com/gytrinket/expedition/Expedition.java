package com.gytrinket.expedition;

import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import top.theillusivec4.curios.api.CuriosApi;

/** Survival rules for this pack. The observer is deliberately not a runtime dependency. */
@Mod(Expedition.ID)
public final class Expedition {
    public static final String ID = "expedition";
    private static final String PERSISTED = "PlayerPersisted";
    private static final String STARTER_FLAG = "expedition_starter_v1";
    private static final ResourceLocation STARTER = ResourceLocation.fromNamespaceAndPath("gytrinket", "transformation_module");
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> TEMPERED_FRAME = ITEMS.registerSimpleItem("tempered_frame");
    public static final DeferredItem<Item> CONDUCTIVE_CORE = ITEMS.registerSimpleItem("conductive_core");
    public static final DeferredItem<Item> TIDAL_CAPACITOR = ITEMS.registerSimpleItem("tidal_capacitor");
    public static final DeferredItem<Item> INFERNAL_CAPACITOR = ITEMS.registerSimpleItem("infernal_capacitor");

    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.DoubleValue VULNERABILITY;
    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        VULNERABILITY = builder.comment("Independent incoming health-damage bonus. 1.0 means +100%, hence x2.",
                "The core applies this after shields, and excludes its internal final-damage replay to avoid doubling twice.")
                .defineInRange("playerVulnerabilityBonus", 1.0, 0.0, 10.0);
        SPEC = builder.build();
    }

    public Expedition(IEventBus bus, ModContainer container) {
        ITEMS.register(bus);
        bus.addListener(this::onCreativeTab);
        container.registerConfig(ModConfig.Type.COMMON, SPEC, "expedition-common.toml");
        NeoForge.EVENT_BUS.addListener(this::onTick);
        NeoForge.EVENT_BUS.addListener(this::onClone);
        NeoForge.EVENT_BUS.addListener(this::onLogin);
    }

    private void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != CreativeModeTabs.INGREDIENTS) return;
        event.accept(TEMPERED_FRAME);
        event.accept(CONDUCTIVE_CORE);
        event.accept(TIDAL_CAPACITOR);
        event.accept(INFERNAL_CAPACITOR);
    }

    private void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) applyVulnerability(player);
    }

    private static void applyVulnerability(ServerPlayer player) {
        AttributeManager.setDynamicAttribute(player.getUUID(), ID, "player_damage_reduction", VULNERABILITY.get());
    }

    private void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // First attempt after equipment is available, then retry once per second.
        if (player.tickCount != 5 && player.tickCount % 20 != 0) return;
        applyVulnerability(player);
        CompoundTag persisted = player.getPersistentData().getCompound(PERSISTED);
        if (persisted.getBoolean(STARTER_FLAG) || !player.isAlive() || player.tickCount < 5) return;
        var inventory = CuriosApi.getCuriosInventory(player);
        if (inventory.isEmpty() || !inventory.get().getCurios().containsKey("shield")) return;
        var stacks = inventory.get().getCurios().get("shield").getStacks();
        if (stacks.getSlots() == 0) return;
        ItemStack gift = new ItemStack(BuiltInRegistries.ITEM.get(STARTER));
        if (gift.isEmpty()) return;
        gift.set(DataComponents.MAX_STACK_SIZE, 1);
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
