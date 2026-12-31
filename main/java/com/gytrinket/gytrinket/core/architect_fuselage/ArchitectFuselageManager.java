package com.gytrinket.gytrinket.core.architect_fuselage;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.entity.construct.AbstractConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructTypes;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanConstructTypes;
import com.gytrinket.gytrinket.core.shield.DisableSystem;
import com.gytrinket.gytrinket.event.PlayerAttributesCalculatedEvent;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.items.ModItems;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 缔造机身（Architect）管理器
 * <p>
 * 仿照新星漂移（Nova Drift）Architect 机身机制：
 * <ul>
 *   <li>同一时间场上仅能部署 1 个活跃构造体，但<strong>不削减</strong>各类构造体原本的数量上限；</li>
 *   <li>各类/各实例构造体仍按自身上限持续构建：同种构造体上限 &gt; 1 或同时携带多种构造体时，
 *       新构造体构建完成后会自动部署并<strong>自毁</strong>旧活跃构造体（触发自毁装置、炉心融解、最终指令等死亡效果）；</li>
 *   <li>当场上已存在多个构造体（例如中途切换装备缔造机身或退出待机阵列）时，
 *       仅保留优先级最高的 1 个（优先级：僚机 &gt; 炮台 &gt; 无人机 &gt; 蜂群）；</li>
 *   <li>为单一构造体提供高额独立乘区强化（+50% 伤害/射速/构建速度、+30% 最大生命值、+20% 大小，由 item_definitions 声明）；</li>
 *   <li>允许玩家按下手动自毁键（默认 G）主动自毁当前活跃构造体并立即开始重新构建。</li>
 * </ul>
 */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class ArchitectFuselageManager {
    public static final String MECHANIC_SET = "architect_fuselage_items";

    private static final Set<UUID> ARCHITECT_PLAYERS = ConcurrentHashMap.newKeySet();

    private ArchitectFuselageManager() {}

    public static boolean hasArchitectFuselage(UUID playerUUID) {
        return playerUUID != null && ARCHITECT_PLAYERS.contains(playerUUID);
    }

    /** 供回归测试显式切换缔造机身状态 */
    public static void setArchitectFuselageActive(UUID playerUUID, boolean active) {
        if (playerUUID == null) return;
        if (active) {
            ARCHITECT_PLAYERS.add(playerUUID);
        } else {
            ARCHITECT_PLAYERS.remove(playerUUID);
        }
    }

    /**
     * 新星漂移缔造机身单构造体保留/构建优先级：
     * 僚机（Ally）&gt; 炮台（Turret）&gt; 无人机（Drone）&gt; 蜂群（Swarm）&gt; 其他。
     */
    public static int constructPriority(String constructId) {
        if (constructId == null) return 0;
        return switch (constructId) {
            case WingmanConstructTypes.WINGMAN -> 400;
            case TurretConstructTypes.TURRET -> 300;
            case DroneConstructTypes.DRONE -> 200;
            case SwarmConstructTypes.SWARM -> 100;
            default -> 50;
        };
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAttributesCalculated(PlayerAttributesCalculatedEvent event) {
        if (!event.isFullRecalculation()) return;
        UUID playerUUID = event.getPlayerUUID();
        MinecraftServer server = event.getPlayer() != null
                ? event.getPlayer().getServer()
                : ServerLifecycleHooks.getCurrentServer();

        boolean hasArchitect = false;
        for (ItemStack stack : PlayerStoreUtils.getEquippedStacks(playerUUID)) {
            if (stack.isEmpty() || DisableSystem.isItemDisabled(playerUUID, stack)) {
                continue;
            }
            Item item = stack.getItem();
            if (item == ModItems.ARCHITECT_FUSELAGE.get() || Config.isArchitectFuselageItem(item)) {
                hasArchitect = true;
                break;
            }
            if (server != null) {
                String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
                if (DefsManager.getEffectiveSpecialMechanicSets(server, itemId).contains(MECHANIC_SET)) {
                    hasArchitect = true;
                    break;
                }
            }
        }

        if (hasArchitect) {
            ARCHITECT_PLAYERS.add(playerUUID);
            ConstructManager.getInstance().markCleanupDirty(playerUUID);
        } else {
            ARCHITECT_PLAYERS.remove(playerUUID);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        ARCHITECT_PLAYERS.remove(event.getEntity().getUUID());
    }

    /**
     * 对单个构造体执行缔造自毁：
     * 使用 {@link ModDamageTypes#CONSTRUCT_SELF_DAMAGE} 伤害源绕过护盾直接结算死亡，
     * 完整触发自毁装置（含炉心融解灼烧）与最终指令等死亡/濒死效果。
     */
    public static void selfDestructConstruct(AbstractConstructEntity construct) {
        if (construct == null || !construct.isAlive() || construct.isRemoved() || construct.level().isClientSide) {
            return;
        }
        construct.invulnerableTime = 0;
        float lethalDamage = Math.max(1000.0F, construct.getMaxHealth() * 100.0F);
        construct.hurt(ModDamageTypes.getConstructSelfDamageSource(construct.level()), lethalDamage);
        construct.invulnerableTime = 0;
    }

    /**
     * 玩家按下手动自毁键时触发：自毁当前维度中处于活跃状态的构造体。
     * 使用 {@link ModDamageTypes#CONSTRUCT_SELF_DAMAGE} 伤害源绕过护盾直接结算死亡，
     * 完整触发自毁装置（含炉心融解灼烧）与重新构建循环。
     *
     * @return 是否成功自毁了至少一个构造体
     */
    public static boolean triggerManualSelfDestruct(ServerPlayer player) {
        if (player == null || player.level().isClientSide) {
            return false;
        }
        UUID playerUUID = player.getUUID();
        if (!hasArchitectFuselage(playerUUID)) {
            return false;
        }

        ConstructManager cm = ConstructManager.getInstance();
        ResourceKey<Level> playerDim = player.level().dimension();
        List<AbstractConstructEntity> targets = new ArrayList<>();

        for (String typeId : cm.getAllConstructTypeIds()) {
            Map<UUID, Entity> entities = cm.getActiveConstructEntities(playerUUID, typeId);
            for (Entity entity : entities.values()) {
                if (entity instanceof AbstractConstructEntity construct
                        && construct.isAlive()
                        && !construct.isRemoved()
                        && construct.level() != null
                        && construct.level().dimension().equals(playerDim)) {
                    targets.add(construct);
                }
            }
        }

        if (targets.isEmpty()) {
            player.displayClientMessage(
                    Component.literal("缔造机身：当前无可自毁的活跃构造体").withStyle(ChatFormatting.GRAY),
                    true);
            return false;
        }

        int destroyed = 0;
        for (AbstractConstructEntity construct : targets) {
            selfDestructConstruct(construct);
            destroyed++;
        }

        if (destroyed > 0) {
            player.displayClientMessage(
                    Component.literal("缔造机身：已手动自毁当前构造体").withStyle(ChatFormatting.AQUA),
                    true);
        }
        return destroyed > 0;
    }
}
