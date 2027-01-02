package com.gytrinket.gytrinket.network;

import com.gytrinket.gytrinket.compat.CuriosCompat;
import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.config.ConfigValueRegistry;
import com.gytrinket.gytrinket.config.PlayModeManager;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.attribute.PanelStatSummary;
import com.gytrinket.gytrinket.core.defs.DefsManager;
import com.gytrinket.gytrinket.core.shield.cooldown.ShieldCooldownManager;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.core.level.ModLevelManager;
import com.gytrinket.gytrinket.core.upgrade.UpgradeData;
import com.gytrinket.gytrinket.core.upgrade.UpgradeManager;
import com.gytrinket.gytrinket.core.random_build.RandomBuildManager;
import com.gytrinket.gytrinket.event.QuickEquipEvent;
import com.gytrinket.gytrinket.network.packet.*;
import com.gytrinket.gytrinket.storage.PlayerStore;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NetworkHandler {

    // ======================== Registration ========================

    public static void registerMessages(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("2");

        // C->S: empty packets
        registrar.playToServer(RequestAttributesPayload.TYPE, RequestAttributesPayload.STREAM_CODEC, RequestAttributesPayload::handle);
        registrar.playToServer(RequestShieldCooldownPayload.TYPE, RequestShieldCooldownPayload.STREAM_CODEC, RequestShieldCooldownPayload::handle);
        registrar.playToServer(SwitchDroneArrayPayload.TYPE, SwitchDroneArrayPayload.STREAM_CODEC, SwitchDroneArrayPayload::handle);
        registrar.playToServer(ElectricDischargePayload.TYPE, ElectricDischargePayload.STREAM_CODEC, ElectricDischargePayload::handle);
        registrar.playToServer(RequestPanelDataPayload.TYPE, RequestPanelDataPayload.STREAM_CODEC, RequestPanelDataPayload::handle);
        registrar.playToServer(SelectPlayModePayload.TYPE, SelectPlayModePayload.STREAM_CODEC, SelectPlayModePayload::handle);
        registrar.playToServer(RequestConfigDataPayload.TYPE, RequestConfigDataPayload.STREAM_CODEC, RequestConfigDataPayload::handle);
        registrar.playToServer(ConfigResetPayload.TYPE, ConfigResetPayload.STREAM_CODEC, ConfigResetPayload::handle);
        registrar.playToServer(AssaultAttackPayload.TYPE, AssaultAttackPayload.STREAM_CODEC, AssaultAttackPayload::handle);
        registrar.playToServer(ToggleExecutePayload.TYPE, ToggleExecutePayload.STREAM_CODEC, ToggleExecutePayload::handle);

        // C->S: with data
        registrar.playToServer(UpgradeConsumePayload.TYPE, UpgradeConsumePayload.STREAM_CODEC, UpgradeConsumePayload::handle);
        registrar.playToServer(UpgradeReturnPayload.TYPE, UpgradeReturnPayload.STREAM_CODEC, UpgradeReturnPayload::handle);
        registrar.playToServer(ConfigUpdatePayload.TYPE, ConfigUpdatePayload.STREAM_CODEC, ConfigUpdatePayload::handle);
        registrar.playToServer(ConfigDeleteItemPayload.TYPE, ConfigDeleteItemPayload.STREAM_CODEC, ConfigDeleteItemPayload::handle);
        registrar.playToServer(ConfigAddItemPayload.TYPE, ConfigAddItemPayload.STREAM_CODEC, ConfigAddItemPayload::handle);
        registrar.playToServer(ConfigRemoveAttrPayload.TYPE, ConfigRemoveAttrPayload.STREAM_CODEC, ConfigRemoveAttrPayload::handle);
        registrar.playToServer(ConfigSpecialMechanicPayload.TYPE, ConfigSpecialMechanicPayload.STREAM_CODEC, ConfigSpecialMechanicPayload::handle);
        registrar.playToServer(ConfigMechanicValuesPayload.TYPE, ConfigMechanicValuesPayload.STREAM_CODEC, ConfigMechanicValuesPayload::handle);
        registrar.playToServer(ConfigShieldTypesPayload.TYPE, ConfigShieldTypesPayload.STREAM_CODEC, ConfigShieldTypesPayload::handle);
        registrar.playToServer(ConfigShieldValuesPayload.TYPE, ConfigShieldValuesPayload.STREAM_CODEC, ConfigShieldValuesPayload::handle);
        registrar.playToServer(AttackStatePayload.TYPE, AttackStatePayload.STREAM_CODEC, AttackStatePayload::handle);
        registrar.playToServer(ChargedAttackPayload.TYPE, ChargedAttackPayload.STREAM_CODEC, ChargedAttackPayload::handle);
        registrar.playToServer(ItemUseChargePayload.TYPE, ItemUseChargePayload.STREAM_CODEC, ItemUseChargePayload::handle);

        // S->C
        registrar.playToClient(ResponseAttributesPayload.TYPE, ResponseAttributesPayload.STREAM_CODEC, ResponseAttributesPayload::handle);
        registrar.playToClient(SyncMovementSpeedMultiplierPayload.TYPE, SyncMovementSpeedMultiplierPayload.STREAM_CODEC, SyncMovementSpeedMultiplierPayload::handle);
        registrar.playToClient(SyncShieldPayload.TYPE, SyncShieldPayload.STREAM_CODEC, SyncShieldPayload::handle);
        registrar.playToClient(AuraParticlePayload.TYPE, AuraParticlePayload.STREAM_CODEC, AuraParticlePayload::handle);
        registrar.playToClient(ReflectParticlePayload.TYPE, ReflectParticlePayload.STREAM_CODEC, ReflectParticlePayload::handle);
        registrar.playToClient(LightningRenderPayload.TYPE, LightningRenderPayload.STREAM_CODEC, LightningRenderPayload::handle);
        registrar.playToClient(SyncLightPointCorePayload.TYPE, SyncLightPointCorePayload.STREAM_CODEC, SyncLightPointCorePayload::handle);
        registrar.playToClient(ExplosiveShieldFlashPayload.TYPE, ExplosiveShieldFlashPayload.STREAM_CODEC, ExplosiveShieldFlashPayload::handle);
        registrar.playToClient(SyncComboCooldownPayload.TYPE, SyncComboCooldownPayload.STREAM_CODEC, SyncComboCooldownPayload::handle);
        registrar.playToClient(SyncAttackStrengthPayload.TYPE, SyncAttackStrengthPayload.STREAM_CODEC, SyncAttackStrengthPayload::handle);
        registrar.playToClient(ShieldParticlePacket.TYPE, ShieldParticlePacket.STREAM_CODEC, ShieldParticlePacket::handle);
        registrar.optional().playToClient(ShieldDecalsPayload.TYPE, ShieldDecalsPayload.STREAM_CODEC, ShieldDecalsPayload::handle);
        registrar.optional().playToClient(AmplifierLinksPayload.TYPE, AmplifierLinksPayload.STREAM_CODEC, AmplifierLinksPayload::handle);
        registrar.optional().playToClient(ShieldRingPayload.TYPE, ShieldRingPayload.STREAM_CODEC, ShieldRingPayload::handle);
        // 护盾破裂：整层壳一次性炸开（碎片由客户端本地铺）
        registrar.playToClient(ShieldBreakBurstPacket.TYPE, ShieldBreakBurstPacket.STREAM_CODEC, ShieldBreakBurstPacket::handle);
        registrar.playToClient(SiphonParticlePayload.TYPE, SiphonParticlePayload.STREAM_CODEC, SiphonParticlePayload::handle);
        registrar.optional().playToClient(SiphonInfallPayload.TYPE, SiphonInfallPayload.STREAM_CODEC, SiphonInfallPayload::handle);
        registrar.playToClient(SyncPlayerDataSnapshotPayload.TYPE, SyncPlayerDataSnapshotPayload.STREAM_CODEC, SyncPlayerDataSnapshotPayload::handle);
        registrar.playToClient(ResponsePanelDataPayload.TYPE, ResponsePanelDataPayload.STREAM_CODEC, ResponsePanelDataPayload::handle);
        registrar.playToClient(FirstRunModeRequiredPayload.TYPE, FirstRunModeRequiredPayload.STREAM_CODEC, FirstRunModeRequiredPayload::handle);
        registrar.playToClient(ResponseConfigDataPayload.TYPE, ResponseConfigDataPayload.STREAM_CODEC, ResponseConfigDataPayload::handle);
        registrar.playToClient(SyncChargedAttackPayload.TYPE, SyncChargedAttackPayload.STREAM_CODEC, SyncChargedAttackPayload::handle);
        registrar.playToClient(SyncBurstFiringPayload.TYPE, SyncBurstFiringPayload.STREAM_CODEC, SyncBurstFiringPayload::handle);
        registrar.playToClient(ChargedSweepParticlePacket.TYPE, ChargedSweepParticlePacket.STREAM_CODEC, ChargedSweepParticlePacket::handle);
        registrar.playToClient(SwarmEnergyWavePayload.TYPE, SwarmEnergyWavePayload.STREAM_CODEC, SwarmEnergyWavePayload::handle);
        registrar.playToClient(ConstructShotPayload.TYPE, ConstructShotPayload.STREAM_CODEC, ConstructShotPayload::handle);
        registrar.optional().playToClient(SwarmWaveBatchPayload.TYPE, SwarmWaveBatchPayload.STREAM_CODEC, SwarmWaveBatchPayload::handle);
        registrar.playToClient(EnergyWaveExplosionPayload.TYPE, EnergyWaveExplosionPayload.STREAM_CODEC, EnergyWaveExplosionPayload::handle);
        registrar.playToClient(ReflectShieldWavePayload.TYPE, ReflectShieldWavePayload.STREAM_CODEC, ReflectShieldWavePayload::handle);
        registrar.playToClient(DroneBeamPayload.TYPE, DroneBeamPayload.STREAM_CODEC, DroneBeamPayload::handle);
        // 模拟爆炸贴图特效
        registrar.playToClient(SimulatedExplosionFXPayload.TYPE, SimulatedExplosionFXPayload.STREAM_CODEC, SimulatedExplosionFXPayload::handle);

        // 幽灵机身
        registrar.playToClient(SyncGhostStealthPayload.TYPE, SyncGhostStealthPayload.STREAM_CODEC, SyncGhostStealthPayload::handle);
        registrar.playToClient(ResponseRandomBuildPayload.TYPE, ResponseRandomBuildPayload.STREAM_CODEC, ResponseRandomBuildPayload::handle);
        registrar.playToClient(SyncModLevelPayload.TYPE, SyncModLevelPayload.STREAM_CODEC, SyncModLevelPayload::handle);
        registrar.playToClient(SyncTokenCountPayload.TYPE, SyncTokenCountPayload.STREAM_CODEC, SyncTokenCountPayload::handle);
        registrar.playToClient(SyncDisabledReasonsPayload.TYPE, SyncDisabledReasonsPayload.STREAM_CODEC, SyncDisabledReasonsPayload::handle);
        registrar.playToServer(SyncGhostMoveSpeedPayload.TYPE, SyncGhostMoveSpeedPayload.STREAM_CODEC, SyncGhostMoveSpeedPayload::handle);

        // 拦截机
        registrar.playToServer(SetInterceptorWeaponPayload.TYPE, SetInterceptorWeaponPayload.STREAM_CODEC, SetInterceptorWeaponPayload::handle);
        registrar.playToClient(SyncInterceptorWeaponPayload.TYPE, SyncInterceptorWeaponPayload.STREAM_CODEC, SyncInterceptorWeaponPayload::handle);
        registrar.playToServer(SetInterceptorAttackModePayload.TYPE, SetInterceptorAttackModePayload.STREAM_CODEC, SetInterceptorAttackModePayload::handle);
        registrar.playToClient(SyncInterceptorAttackModePayload.TYPE, SyncInterceptorAttackModePayload.STREAM_CODEC, SyncInterceptorAttackModePayload::handle);
        registrar.playToClient(ConfigDefsSyncPayload.TYPE, ConfigDefsSyncPayload.STREAM_CODEC, ConfigDefsSyncPayload::handle);
        // 客户端进入世界时主动拉取定义覆盖层与物品属性表（定义同步）
        registrar.playToServer(ClientSyncRequestPayload.TYPE, ClientSyncRequestPayload.STREAM_CODEC, ClientSyncRequestPayload::handle);
        registrar.playToServer(SetInterceptorAmmoPayload.TYPE, SetInterceptorAmmoPayload.STREAM_CODEC, SetInterceptorAmmoPayload::handle);
        registrar.playToServer(GhostFuselageAttackPayload.TYPE, GhostFuselageAttackPayload.STREAM_CODEC, GhostFuselageAttackPayload::handle);
        registrar.playToServer(ArchitectSelfDestructPayload.TYPE, ArchitectSelfDestructPayload.STREAM_CODEC, ArchitectSelfDestructPayload::handle);
        registrar.playToServer(RequestRandomBuildPayload.TYPE, RequestRandomBuildPayload.STREAM_CODEC, RequestRandomBuildPayload::handle);
        registrar.playToServer(RandomBuildEquipPayload.TYPE, RandomBuildEquipPayload.STREAM_CODEC, RandomBuildEquipPayload::handle);
        registrar.playToServer(RequestRefreshRandomPoolPayload.TYPE, RequestRefreshRandomPoolPayload.STREAM_CODEC, RequestRefreshRandomPoolPayload::handle);
        registrar.playToServer(SortLightPointCorePayload.TYPE, SortLightPointCorePayload.STREAM_CODEC, SortLightPointCorePayload::handle);

        // 弹射物大小同步
        registrar.playToClient(ProjectileScalePayload.TYPE, ProjectileScalePayload.STREAM_CODEC, ProjectileScalePayload::handle);

        // 配置项界面（在线调整 Config 值）
        registrar.playToServer(ConfigValuesRequestPayload.TYPE, ConfigValuesRequestPayload.STREAM_CODEC, ConfigValuesRequestPayload::handle);
        registrar.playToServer(ConfigValueUpdatePayload.TYPE, ConfigValueUpdatePayload.STREAM_CODEC, ConfigValueUpdatePayload::handle);
        registrar.playToClient(ConfigValuesSyncPayload.TYPE, ConfigValuesSyncPayload.STREAM_CODEC, ConfigValuesSyncPayload::handle);
    }

    // ======================== Helper send methods ========================

    /** 每次"一次受击"的编号：同一批粒子共用一个 id，客户端靠它判断新一圈 */
    private static int shieldBurstCounter = 0;

    public static int nextShieldBurstId() {
        return ++shieldBurstCounter;
    }

    public static void sendShieldRing(Entity anchor, double originHeight, Vec3 direction, int burstId, boolean inward) {
        if (!(anchor.level() instanceof ServerLevel level)) return;
        ShieldRingPayload ring = new ShieldRingPayload(anchor.getId(), originHeight, direction,
                burstId, inward, Config.SHIELD_RING_STAGGER.get());
        List<ServerPlayer> viewers = level.getChunkSource().chunkMap.getPlayersWatching(anchor);
        List<ShieldParticlePacket> legacy = new ArrayList<>();
        for (ServerPlayer viewer : viewers) sendRingToViewer(viewer, ring, legacy);
        if (anchor instanceof ServerPlayer self) sendRingToViewer(self, ring, legacy);
    }

    private static void sendRingToViewer(ServerPlayer viewer, ShieldRingPayload ring, List<ShieldParticlePacket> legacy) {
        if (viewer.connection == null || viewer.connection.getConnection().channel() == null) {
            return;
        }
        if (viewer.connection.hasChannel(ShieldRingPayload.TYPE)) {
            PacketDistributor.sendToPlayer(viewer, ring);
            return;
        }
        // Peers without the optional ring channel understand the original point packets.
        if (legacy.isEmpty()) ring.forEachParticle(legacy::add);
        for (ShieldParticlePacket point : legacy) PacketDistributor.sendToPlayer(viewer, point);
    }

    public static void sendShieldParticleToPlayer(ServerPlayer player, net.minecraft.world.entity.Entity trackedEntity,
                                                   double x, double y, double z,
                                                   double dirX, double dirY, double dirZ,
                                                   double originX, double originY, double originZ,
                                                   int delayTicks, int burstId) {
        double originOffsetX = originX - trackedEntity.getX();
        double originOffsetY = originY - trackedEntity.getY();
        double originOffsetZ = originZ - trackedEntity.getZ();
        double offsetX = x - originX;
        double offsetY = y - originY;
        double offsetZ = z - originZ;

        PacketDistributor.sendToPlayersTrackingEntityAndSelf(trackedEntity,
            new ShieldParticlePacket(trackedEntity.getId(), originOffsetX, originOffsetY, originOffsetZ, offsetX, offsetY, offsetZ, dirX, dirY, dirZ, delayTicks, burstId));
    }

    /**
     * 护盾破裂：把"整层壳炸开"这件事发给能看到该实体的所有人（含玩家自己）。
     *
     * @param shieldOwner   护盾持有者
     * @param trackedEntity 碎片锚定的主体（护盾球心所在实体）
     * @param dirX          冲击方向（球心 → 受击点），无方向传 0
     */
    public static void sendShieldBreakBurst(ServerPlayer shieldOwner,
                                            net.minecraft.world.entity.Entity trackedEntity,
                                            double centerX, double centerY, double centerZ,
                                            double dirX, double dirY, double dirZ,
                                            int burstId, int seed) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(trackedEntity,
            new ShieldBreakBurstPacket(trackedEntity.getId(), centerX, centerY, centerZ,
                dirX, dirY, dirZ, burstId, seed));
    }

    public static void sendShieldSyncToPlayer(ServerPlayer player, double currentShield, double maxShield) {
        ShieldVisualSync.markDirty(player, currentShield, maxShield);
    }

    /** 构建护盾同步消息：按物品实例聚合护盾类型状态（同 itemId 多件：aura 取或、siphon 求和、amplification 取最大） */
    public static SyncShieldPayload buildShieldSyncMessage(ServerPlayer player, double currentShield, double maxShield) {
        java.util.UUID uuid = player.getUUID();
        int currentCooldown = ShieldCooldownManager.getCurrentCooldown(uuid);
        int maxCooldown = ShieldCooldownManager.getMaxCooldown(uuid);
        double adaptiveArmorReduction = com.gytrinket.gytrinket.core.damage.AdaptiveArmorManager.calculateDamageReduction(player);
        double shieldEffectRadius = AttributeManager.getGroupAttribute(uuid, "shield_effect_radius");
        int[] protectedEntityIds = com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager.getProtectedEntityIds(uuid, player.serverLevel());

        java.util.Map<String, SyncShieldPayload.ItemShieldState> byItem = new java.util.LinkedHashMap<>();
        for (com.gytrinket.gytrinket.core.shield.type.IShieldType.ShieldTypeData data :
                com.gytrinket.gytrinket.core.shield.type.ShieldTypeManager.getPlayerShieldTypes(uuid)) {
            if (!data.active()) continue;
            String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(data.source().getItem()).toString();
            SyncShieldPayload.ItemShieldState state = byItem.computeIfAbsent(itemId, k -> new SyncShieldPayload.ItemShieldState(k));
            String typeName = data.type().getName();
            if ("aura".equals(typeName)) {
                if (com.gytrinket.gytrinket.core.shield.type.AuraShieldType.isAuraDamagingForItem(uuid, itemId)) state.auraDamaging = true;
                state.auraRadius = DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                        "aura", "radius", com.gytrinket.gytrinket.core.defs.ShieldValueDefs.defaultValueOf("aura", "radius", 3.5)) * shieldEffectRadius;
            } else if ("siphon".equals(typeName) && !ShieldManager.isInstancePoolEmpty(uuid, itemId, typeName)) {
                state.siphonStacks += com.gytrinket.gytrinket.core.shield.type.SiphonShieldType.getSiphonStacksForItem(uuid, itemId);
                if (com.gytrinket.gytrinket.core.shield.type.SiphonShieldType.isSiphoningForItem(uuid, itemId)) {
                    state.siphonRadius = DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                            "siphon", "radius", com.gytrinket.gytrinket.core.defs.ShieldValueDefs.defaultValueOf("siphon", "radius", 4.0)) * shieldEffectRadius;
                }
            } else if ("amplification".equals(typeName)) {
                state.amplificationProgress = Math.max(state.amplificationProgress,
                    com.gytrinket.gytrinket.core.shield.type.AmplificationShieldType.getProgressForItem(uuid, itemId));
                state.amplificationRadius = DefsManager.resolveShieldTypeValueForItem(player.getServer(), itemId,
                        "amplification", "check_radius",
                        com.gytrinket.gytrinket.core.defs.ShieldValueDefs.defaultValueOf("amplification", "check_radius", 5.0)) * shieldEffectRadius;
            }
        }
        // 护盾实例列表（ShieldInstance 镜像，客户端 HUD 顶条按焦点实例显示池量/冷却）
        java.util.List<SyncShieldPayload.InstanceShieldData> instances = new ArrayList<>();
        for (com.gytrinket.gytrinket.core.shield.ShieldInstance inst : com.gytrinket.gytrinket.core.shield.ShieldManager.getInstances(uuid)) {
            instances.add(new SyncShieldPayload.InstanceShieldData(
                    inst.getItemId(), inst.getShieldTypeName() == null ? "" : inst.getShieldTypeName(),
                    inst.getCurrentShield(), inst.getMaxShield(), inst.getLockedShield(), inst.isBroken(),
                    inst.getCooldownProgress(), inst.getMaxCooldown()));
        }
        double lockedShield = com.gytrinket.gytrinket.core.shield.ShieldManager.getLockedShield(uuid);
        return new SyncShieldPayload(currentShield, maxShield, lockedShield, currentCooldown, maxCooldown, adaptiveArmorReduction,
            protectedEntityIds, new ArrayList<>(byItem.values()), instances);
    }

    public static void sendShieldCooldownRequestToServer() {
        PacketDistributor.sendToServer(new RequestShieldCooldownPayload());
    }

    /** 客户端：请求整理光点核心容器（容器界面内鼠标中键） */
    public static void sendSortLightPointCore() {
        PacketDistributor.sendToServer(new SortLightPointCorePayload());
    }

    public static void sendAuraParticlesToPlayer(ServerPlayer player, double x, double y, double z, double radius) {
        PacketDistributor.sendToPlayersNear(player.serverLevel(), null, x, y, z, 64 + Math.abs(radius), new AuraParticlePayload(x, y, z, radius));
    }

    /** 向爆炸附近的观察者发送贴图特效 */
    public static void sendSimulatedExplosionFX(net.minecraft.server.level.ServerLevel level, Vec3 center, double radius) {
        PacketDistributor.sendToPlayersNear(level, null, center.x, center.y, center.z, 96 + Math.abs(radius),
            new SimulatedExplosionFXPayload(center.x, center.y, center.z, radius));
    }

    public static void sendReflectParticlesToPlayer(ServerPlayer player, double x, double y, double z,
                                                     double dirX, double dirY, double dirZ,
                                                     int particleCount, double maxAngleDegrees, double speedMultiplier) {
        PacketDistributor.sendToPlayersNear(player.serverLevel(), null, x, y, z, 64, new ReflectParticlePayload(x, y, z, dirX, dirY, dirZ, particleCount, maxAngleDegrees, speedMultiplier));
    }

    public static void sendLightningToAll(net.minecraft.server.level.ServerLevel level, List<com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment> segments) {
        sendLightningToAll(level, segments, 6, -1.0f);
    }

    public static void sendLightningToAll(net.minecraft.server.level.ServerLevel level, List<com.gytrinket.gytrinket.core.attack_mode.electric_discharge.ElectricDischargeManager.LightningSegment> segments, int duration, float maxWidth) {
        if (segments.isEmpty()) return;
        // Include distant endpoints and branches even if their origin is outside the viewer's range.
        var first = segments.getFirst();
        net.minecraft.world.phys.AABB bounds = new net.minecraft.world.phys.AABB(first.start(), first.end());
        for (var segment : segments) {
            bounds = bounds.minmax(new net.minecraft.world.phys.AABB(segment.start(), segment.end()));
        }
        bounds = bounds.inflate(Math.max(96, 16 * level.getServer().getPlayerList().getViewDistance()));
        LightningRenderPayload payload = null;
        for (ServerPlayer viewer : level.players()) {
            if (!bounds.contains(viewer.position())) continue;
            if (payload == null) payload = LightningRenderPayload.fromSegments(segments, duration, maxWidth);
            PacketDistributor.sendToPlayer(viewer, payload);
        }
    }

    public static void sendSwarmEnergyWaveToAll(net.minecraft.server.level.ServerLevel level, int entityId, Vec3 position, Vec3 direction, boolean isRepair) {
        if (entityId == -1 && !isRepair) {
            SwarmWaveSync.queue(level, position, direction);
            return;
        }
        PacketDistributor.sendToPlayersNear(level, null, position.x, position.y, position.z, 96, new SwarmEnergyWavePayload(entityId, position.x, position.y, position.z, direction.x, direction.y, direction.z, isRepair));
    }

    public static void sendEnergyWaveExplosionToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double splashLength) {
        sendEnergyWaveExplosionToAll(level, center, direction, splashLength, -1, 0, 0.0);
    }

    public static void sendEnergyWaveExplosionToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double splashLength, int positionSyncEntityId) {
        sendEnergyWaveExplosionToAll(level, center, direction, splashLength, positionSyncEntityId, 0, 0.0);
    }

    public static void sendEnergyWaveExplosionToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double splashLength, int positionSyncEntityId, int colorType) {
        sendEnergyWaveExplosionToAll(level, center, direction, splashLength, positionSyncEntityId, colorType, 0.0);
    }

    public static void sendEnergyWaveExplosionToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double splashLength, int positionSyncEntityId, int colorType, double offsetDistance) {
        PacketDistributor.sendToPlayersNear(level, null, center.x, center.y, center.z, 96 + Math.abs(splashLength) + Math.abs(offsetDistance), new EnergyWaveExplosionPayload(center.x, center.y, center.z, direction.x, direction.y, direction.z, splashLength, positionSyncEntityId, colorType, offsetDistance));
    }

    public static void sendReflectShieldWaveToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double length, int positionSyncEntityId, double offsetDistance) {
        sendReflectShieldWaveToAll(level, center, direction, length, -1.0, positionSyncEntityId, offsetDistance);
    }

    public static void sendReflectShieldWaveToAll(net.minecraft.server.level.ServerLevel level, Vec3 center, Vec3 direction, double length, double sizeScale, int positionSyncEntityId, double offsetDistance) {
        PacketDistributor.sendToPlayersNear(level, null, center.x, center.y, center.z, 96 + Math.abs(length) + Math.abs(offsetDistance),
                new ReflectShieldWavePayload(center.x, center.y, center.z, direction.x, direction.y, direction.z, length, sizeScale, positionSyncEntityId, offsetDistance));
    }

    public static void sendDroneBeamToAll(net.minecraft.server.level.ServerLevel level, Vec3 startPos, Vec3 direction, float length, int durationTicks, boolean isCommander) {
        Vec3 mid = startPos.add(direction.scale(length * 0.5));
        PacketDistributor.sendToPlayersNear(level, null, mid.x, mid.y, mid.z, 96 + Math.abs(length),
                new DroneBeamPayload(startPos.x, startPos.y, startPos.z, direction.x, direction.y, direction.z, length, durationTicks, isCommander));
    }

    public static void sendExplosiveShieldFlashToAll(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Entity entity) {
        sendExplosiveShieldFlashToAll(level, entity.getX(), entity.getY() + entity.getBbHeight() / 2.0, entity.getZ());
    }

    public static void sendExplosiveShieldFlashToAll(net.minecraft.server.level.ServerLevel level, double x, double y, double z) {
        PacketDistributor.sendToPlayersNear(level, null, x, y, z, 64, new ExplosiveShieldFlashPayload(x, y, z));
    }

    public static void sendLightPointCoreSyncToClient(ServerPlayer player, ListTag itemList, int slotCount) {
        PacketDistributor.sendToPlayer(player, new SyncLightPointCorePayload(itemList, slotCount));
    }

    public static void sendComboCooldownToPlayer(ServerPlayer player, boolean inCooldown, int remainingTicks) {
        PacketDistributor.sendToPlayer(player, new SyncComboCooldownPayload(inCooldown, remainingTicks));
    }

    public static void sendAttackStrengthToPlayer(ServerPlayer player, boolean reflectToFull) {
        PacketDistributor.sendToPlayer(player, new SyncAttackStrengthPayload(reflectToFull));
    }

    public static void sendSiphonParticlesToPlayer(ServerPlayer player, LivingEntity anchor, LivingEntity target, Vec3 contact) {
        Vec3 feet = anchor.position().add(0, 0.05, 0);
        double range = 64 + contact.distanceTo(feet);
        var infall = new SiphonInfallPayload(anchor.getId(), target.getId(), contact, feet, target.getBbHeight());
        Vec3 legacyOrigin = target.position().add(0, target.getBbHeight() * 0.49, 0);
        var legacy = new SiphonParticlePayload(legacyOrigin.x, legacyOrigin.y, legacyOrigin.z, target.getBbHeight(),
                feet.x, anchor.getY() + anchor.getBbHeight() * 0.5, feet.z);
        for (ServerPlayer viewer : player.serverLevel().players()) {
            if (viewer.distanceToSqr(contact) > range * range) continue;
            PacketDistributor.sendToPlayer(viewer, viewer.connection.hasChannel(SiphonInfallPayload.TYPE) ? infall : legacy);
        }
    }

    public static void sendPlayerDataSnapshotToClient(ServerPlayer player, CompoundTag snapshotData) {
        PacketDistributor.sendToPlayer(player, new SyncPlayerDataSnapshotPayload(snapshotData));
    }

    public static void sendChargedAttackSyncToPlayer(ServerPlayer player, double chargeValue) {
        double attackDamage = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        double chargedDamage = attackDamage * (1.0 + chargeValue);
        PacketDistributor.sendToPlayer(player, new SyncChargedAttackPayload(chargeValue, chargedDamage));
    }

    public static void sendBurstFiringToPlayer(ServerPlayer player, boolean isBurstFiring) {
        PacketDistributor.sendToPlayer(player, new SyncBurstFiringPayload(isBurstFiring));
    }

    public static void sendChargedSweepParticleToAll(ServerPlayer player, double x, double y, double z,
                                                       float yaw, float pitch, float scale,
                                                       long gameTime, int lifetime) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new ChargedSweepParticlePacket(x, y, z, yaw, pitch, scale, gameTime, lifetime));
    }

    public static void sendInterceptorWeaponToPlayer(ServerPlayer player, ItemStack weapon) {
        PacketDistributor.sendToPlayer(player, new SyncInterceptorWeaponPayload(weapon));
    }

    public static void sendInterceptorAttackModeToPlayer(ServerPlayer player, com.gytrinket.gytrinket.core.entity.construct.wingman.InterceptorAttackMode attackMode) {
        PacketDistributor.sendToPlayer(player, new SyncInterceptorAttackModePayload(attackMode.getSerializedName()));
    }

    // ======================== Internal send helpers ========================

    /** 生成并推送随机构建随机池到客户端 */
    public static void sendRandomBuildPoolToPlayer(ServerPlayer player) {
        sendRandomBuildPoolToPlayer(player, false);
    }

    /** 生成并推送随机构建随机池到客户端
     *  @param avoidLast 为 true 时尽量不与上一轮随机池重复（刷新用） */
    public static void sendRandomBuildPoolToPlayer(ServerPlayer player, boolean avoidLast) {
        List<String> lastPool = avoidLast ? RandomBuildManager.getCurrentPool(player.getUUID()) : List.of();
        List<String> pool = RandomBuildManager.generatePool(player, new java.util.HashSet<>(lastPool));
        PacketDistributor.sendToPlayer(player, new ResponseRandomBuildPayload(pool));
    }

    /** 同步光点等级/经验/升级点到客户端 */
    public static void sendModLevelSyncToPlayer(ServerPlayer player) {
        java.util.UUID uuid = player.getUUID();
        PacketDistributor.sendToPlayer(player, new SyncModLevelPayload(
            ModLevelManager.getModLevel(uuid),
            ModLevelManager.getUpgradeExp(uuid),
            ModLevelManager.getUpgradePoints(uuid),
            ModLevelManager.getRandomPoints(uuid)));
    }

    /** 同步玩家背包代币数量到客户端（随机构建代币机制） */
    public static void sendTokenCountToPlayer(ServerPlayer player) {
        sendTokenCountToPlayer(player, RandomBuildManager.countTokens(player));
    }

    public static void sendTokenCountToPlayer(ServerPlayer player, int count) {
        PacketDistributor.sendToPlayer(player, new SyncTokenCountPayload(count));
    }

    /**
     * 计算玩家光点核心各槽位禁用原因（按当前容量，空串表示未禁用）
     * 玩家面板（ResponsePanelDataPayload）与容器界面（SyncDisabledReasonsPayload）共用此入口
     */
    public static java.util.List<String> buildDisabledReasons(ServerPlayer player) {
        java.util.List<String> reasons = new ArrayList<>();
        PlayerStore store = PlayerStoreManager.getPlayerStore(player);
        if (store != null) {
            int slotCount = store.getItemHandler().getSlots();
            for (int i = 0; i < slotCount; i++) {
                ItemStack stack = store.getItemHandler().getStackInSlot(i);
                if (!stack.isEmpty()) {
                    String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    String reason = com.gytrinket.gytrinket.core.shield.DisableSystem.getDisabledReason(player.getUUID(), itemId);
                    reasons.add(reason != null ? reason : "");
                } else {
                    reasons.add("");
                }
            }
        }
        return reasons;
    }

    /** 同步光点核心各槽位禁用原因到客户端（容器界面灰色遮罩用） */
    public static void sendDisabledReasonsToPlayer(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new SyncDisabledReasonsPayload(buildDisabledReasons(player)));
    }

    /**
     * 判断饰品栏物品是否注册了本模组属性或特殊机制（决定是否在玩家面板显示）。
     * <p>
     * 复用 {@link QuickEquipEvent#isQuickEquipItem} 的统一判定：注册了本模组属性，
     * 或注册了护盾类型/机身/任意模块等特殊机制（datapack 可配置任意命名空间物品）。
     */
    private static boolean isGytrinketRegisteredItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return QuickEquipEvent.isQuickEquipItem(itemId, stack.getItem());
    }

    public static void sendPanelUpdate(ServerPlayer player) {
        // 首次运行配置尚未决定时限制 H 键面板：只下发游玩模式选择界面，不发送常规面板数据
        if (PlayModeManager.isSelectionRequired()) {
            PacketDistributor.sendToPlayer(player, new FirstRunModeRequiredPayload());
            return;
        }
        Map<String, Double> attributes = new HashMap<>(AttributeManager.getActivePlayerAttributes(player.getUUID()));
        attributes.putAll(PanelStatSummary.build(player));
        PlayerStore store = PlayerStoreManager.getPlayerStore(player);
        ListTag items = new ListTag();
        int slotCount = 0;
        ListTag upgradeTargets = new ListTag();
        String[] disabledReasons = new String[0];
        if (store != null) {
            slotCount = store.getItemHandler().getSlots();
            disabledReasons = buildDisabledReasons(player).toArray(new String[0]);
            for (int i = 0; i < slotCount; i++) {
                ItemStack stack = store.getItemHandler().getStackInSlot(i);
                if (!stack.isEmpty()) {
                    CompoundTag itemTag = (CompoundTag) stack.save(player.registryAccess());
                    itemTag.putInt("slot", i);
                    items.add(itemTag);
                }
            }
            if (Config.UPGRADE_SYSTEM_ENABLED.get()) {
                UpgradeData upgradeData = UpgradeManager.getUpgradeData(player.getUUID());
                upgradeTargets = UpgradeManager.buildUpgradeTargets(
                    store.getItemHandler(), upgradeData,
                    player.serverLevel().getRecipeManager(),
                    player.serverLevel().registryAccess()
                );
            }
        }

        // 光点核心内容扩展：饰品栏（Curios）中注册了本模组属性或特殊机制的物品，同样显示在玩家面板装备区
        if (CuriosCompat.isCuriosLoaded()) {
            int curiosSlotBase = slotCount;
            for (ItemStack stack : CuriosCompat.getEquippedCurios(player)) {
                if (isGytrinketRegisteredItem(stack)) {
                    CompoundTag itemTag = (CompoundTag) stack.save(player.registryAccess());
                    itemTag.putInt("slot", curiosSlotBase++);
                    items.add(itemTag);
                }
            }
            slotCount = curiosSlotBase;
        }

        UpgradeData upgradeData = UpgradeManager.getUpgradeData(player.getUUID());
        CompoundTag upgradeTag = upgradeData.save();
        int modLevel = ModLevelManager.getModLevel(player.getUUID());
        int upgradeExp = ModLevelManager.getUpgradeExp(player.getUUID());
        int upgradePoints = ModLevelManager.getUpgradePoints(player.getUUID());
        int randomPoints = ModLevelManager.getRandomPoints(player.getUUID());
        int tokenCount = RandomBuildManager.countTokens(player);
        PacketDistributor.sendToPlayer(player,
            new ResponsePanelDataPayload(attributes, items, slotCount, upgradeTag, upgradeTargets, modLevel, upgradeExp, upgradePoints, randomPoints, tokenCount, disabledReasons));
    }

    public static void sendConfigDataToPlayer(ServerPlayer player) {
        ResponseConfigDataPayload msg = buildConfigDataMessage(true);
        PacketDistributor.sendToPlayer(player, msg);
    }

    public static void sendConfigDataToAllPlayers(ServerPlayer source) {
        ResponseConfigDataPayload msg = buildConfigDataMessage(false);
        for (var p : source.server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(p, msg);
        }
    }

    /** 「应用」后把运行时定义覆盖数据同步给所有客户端（面板/提示实时显示生效状态） */
    public static void sendDefsOverridesToAllPlayers(ServerPlayer source) {
        ConfigDefsSyncPayload msg = new ConfigDefsSyncPayload(
                DefsManager.getServerSpecialMechanicOverrides(),
                DefsManager.getServerShieldTypeOverrides());
        for (var p : source.server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(p, msg);
        }
    }

    /** 把运行时定义覆盖数据同步给单个客户端（打开配置界面热重载后单播最新覆盖） */
    public static void sendDefsOverridesToPlayer(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ConfigDefsSyncPayload(
                DefsManager.getServerSpecialMechanicOverrides(),
                DefsManager.getServerShieldTypeOverrides()));
    }

    private static ResponseConfigDataPayload buildConfigDataMessage(boolean openScreen) {
        // 物品列表 = 声明属性的物品（覆写层 + 权威定义） ∪ 注册了特殊机制的物品 ∪ 定义了护盾类型的物品 ∪ UI 禁用态物品（供再次删除回退）
        java.util.LinkedHashSet<String> itemIds = new java.util.LinkedHashSet<>(DefsManager.getEffectiveItemAttributeItemIds());
        itemIds.addAll(DefsManager.getSpecialMechanicItems());
        itemIds.addAll(DefsManager.getItemShieldTypes().keySet());
        itemIds.addAll(DefsManager.getUiDisabledItemIds());

        ListTag itemConfigList = new ListTag();
        for (String itemId : itemIds) {
            CompoundTag itemTag = new CompoundTag();
            itemTag.putString("itemId", itemId);
            itemTag.putBoolean("uiDisabled", DefsManager.isUiDisabledItem(itemId));
            ListTag attrsTag = new ListTag();
            // 有效属性 = 权威定义 + 覆写层合并（服务端权威数据源，客户端 tooltip/UI 显示链）
            Map<String, DefsManager.ParamValue> effective = DefsManager.getEffectiveItemAttributes(itemId);
            if (effective != null) {
                for (var entry : effective.entrySet()) {
                    CompoundTag attrTag = new CompoundTag();
                    attrTag.putString("name", entry.getKey());
                    attrTag.putDouble("value", entry.getValue().value());
                    attrsTag.add(attrTag);
                }
            }
            itemTag.put("attributes", attrsTag);
            itemConfigList.add(itemTag);
        }

        List<String> allAttrs = new ArrayList<>(AttributeManager.getAllRegisteredAttributes());
        Collections.sort(allAttrs);

        return new ResponseConfigDataPayload(itemConfigList, allAttrs, openScreen);
    }

    // ======================== 配置项界面（ConfigValueRegistry 同步） ========================

    private static ConfigValuesSyncPayload buildConfigValuesSyncMessage(boolean openScreen) {
        List<String> ids = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (ConfigValueRegistry.Entry e : ConfigValueRegistry.entries()) {
            if (e.clientOnly) continue;
            ids.add(e.id);
            values.add(e.getter.getAsDouble());
        }
        return new ConfigValuesSyncPayload(ids, values, openScreen);
    }

    /** 服务端：把全部配置项当前值推送给指定玩家（openScreen=true 时客户端直接打开配置项界面） */
    public static void sendConfigValuesToPlayer(ServerPlayer player, boolean openScreen) {
        PacketDistributor.sendToPlayer(player, buildConfigValuesSyncMessage(openScreen));
    }

    /** 服务端：广播全部配置项当前值给所有玩家（配置修改落盘后调用，保持多端一致） */
    public static void sendConfigValuesToAllPlayers(ServerPlayer source, boolean openScreen) {
        ConfigValuesSyncPayload msg = buildConfigValuesSyncMessage(openScreen);
        for (var p : source.server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(p, msg);
        }
    }
}
