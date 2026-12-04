package com.gytrinket.gytrinket.network;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.core.shield.type.AmplificationShieldType;
import com.gytrinket.gytrinket.core.shield_transfer.ShieldTransferManager;
import com.gytrinket.gytrinket.network.packet.AmplifierLinksPayload;
import com.gytrinket.gytrinket.network.packet.ShieldDecalsPayload;
import com.gytrinket.gytrinket.network.packet.ShieldDecalsPayload.Visual;
import com.gytrinket.gytrinket.network.packet.SyncShieldPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Coalesce HUD mutations within one tick and publish changed decals to the viewers of each anchor. */
@EventBusSubscriber(modid = gytrinket.MODID)
public final class ShieldVisualSync {
    private record Pool(double current, double max) {}
    private static Map<ServerPlayer, Pool> pending = new HashMap<>();
    private static Map<ServerPlayer, Pool> sending = new HashMap<>();
    private static final Map<ServerPlayer, Set<Entity>> BY_OWNER = new HashMap<>();
    private static final Map<Entity, Map<ServerPlayer, ShieldDecalsPayload>> BY_ANCHOR = new HashMap<>();
    private static final Map<ServerPlayer, Map<Entity, AmplifierLinksPayload>> AMPLIFIER_LINKS_BY_OWNER = new HashMap<>();
    private static final Map<Entity, AmplifierLinksPayload> AMPLIFIER_LINKS_BY_ANCHOR = new HashMap<>();

    private ShieldVisualSync() {}

    static void markDirty(ServerPlayer player, double current, double max) {
        pending.put(player, new Pool(current, max));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void flush(ServerTickEvent.Post event) {
        if (pending.isEmpty()) return;
        var spare = sending;
        sending = pending;
        pending = spare;
        for (var entry : sending.entrySet()) {
            ServerPlayer owner = entry.getKey();
            if (owner.isRemoved()) continue;
            Pool pool = entry.getValue();
            SyncShieldPayload hud = NetworkHandler.buildShieldSyncMessage(owner,
                    pool.current, pool.max);
            PacketDistributor.sendToPlayer(owner, hud);
            publish(owner, hud);
        }
        sending.clear();
    }

    private static void publish(ServerPlayer owner, SyncShieldPayload hud) {
        List<Visual> visuals = hud.currentShield() <= 0 ? List.of() : hud.shieldStates().stream()
                .filter(s -> s.auraDamaging || s.siphonRadius > 0 || s.amplificationProgress > 0)
                .map(Visual::from).toList();
        Set<Entity> next = new HashSet<>();
        if (!visuals.isEmpty()) {
            if (hud.protectedEntityIds().length == 0 && ShieldTransferManager.shouldProtectPlayer(owner)) {
                next.add(owner);
            }
            for (int id : hud.protectedEntityIds()) {
                Entity anchor = owner.serverLevel().getEntity(id);
                if (anchor != null) next.add(anchor);
            }
        }
        publishAmplifierLinks(owner, visuals, next);
        if (visuals.isEmpty() && !BY_OWNER.containsKey(owner)) return;
        Set<Entity> previous = BY_OWNER.getOrDefault(owner, Set.of());
        for (Entity anchor : previous) {
            if (!next.contains(anchor)) remove(owner, anchor);
        }
        if (next.isEmpty()) BY_OWNER.remove(owner);
        else BY_OWNER.put(owner, next);
        for (Entity anchor : next) {
            var sources = BY_ANCHOR.computeIfAbsent(anchor, unused -> new HashMap<>());
            ShieldDecalsPayload cached = sources.get(owner);
            if (cached != null && cached.visuals().equals(visuals)) continue;
            var msg = new ShieldDecalsPayload(owner.getUUID(), anchor.getId(), visuals);
            sources.put(owner, msg);
            broadcast(owner, anchor, msg);
        }
    }

    private static void publishAmplifierLinks(ServerPlayer owner, List<Visual> visuals, Set<Entity> anchors) {
        var items = visuals.stream().filter(visual -> visual.progress() > 0).map(Visual::itemId).toList();
        var previousByAnchor = AMPLIFIER_LINKS_BY_OWNER.get(owner);

        // 清理已失效或不再属于该玩家的旧锚点连线（例如护盾移植后清除玩家位置的旧连线）
        if (previousByAnchor != null) {
            var it = previousByAnchor.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                Entity oldAnchor = entry.getKey();
                if (items.isEmpty() || !anchors.contains(oldAnchor)) {
                    it.remove();
                    AMPLIFIER_LINKS_BY_ANCHOR.remove(oldAnchor, entry.getValue());
                    if (!oldAnchor.isRemoved()) {
                        broadcastAmplifierLinks(oldAnchor, new AmplifierLinksPayload(oldAnchor.getId(), List.of()));
                    }
                }
            }
            if (previousByAnchor.isEmpty()) {
                AMPLIFIER_LINKS_BY_OWNER.remove(owner);
                previousByAnchor = null;
            }
        }

        if (items.isEmpty() || anchors.isEmpty()) return;

        for (Entity anchor : anchors) {
            var links = AmplificationShieldType.getVisualLinks(owner, anchor.getId(), items);
            AmplifierLinksPayload previous = previousByAnchor != null ? previousByAnchor.get(anchor) : null;
            if (previous == null ? links.isEmpty() : previous.links().equals(links)) continue;

            var message = new AmplifierLinksPayload(anchor.getId(), links);
            if (links.isEmpty()) {
                if (previousByAnchor != null) {
                    previousByAnchor.remove(anchor);
                    if (previousByAnchor.isEmpty()) {
                        AMPLIFIER_LINKS_BY_OWNER.remove(owner);
                        previousByAnchor = null;
                    }
                }
                if (previous != null) AMPLIFIER_LINKS_BY_ANCHOR.remove(anchor, previous);
            } else {
                if (previousByAnchor == null) {
                    previousByAnchor = new HashMap<>();
                    AMPLIFIER_LINKS_BY_OWNER.put(owner, previousByAnchor);
                }
                previousByAnchor.put(anchor, message);
                AMPLIFIER_LINKS_BY_ANCHOR.put(anchor, message);
            }
            broadcastAmplifierLinks(anchor, message);
        }
    }

    private static void broadcastAmplifierLinks(Entity anchor, AmplifierLinksPayload message) {
        if (!(anchor.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
        for (ServerPlayer viewer : level.getChunkSource().chunkMap.getPlayersWatching(anchor)) {
            sendAmplifierLinks(viewer, message);
        }
        if (anchor instanceof ServerPlayer self) {
            sendAmplifierLinks(self, message);
        }
    }

    private static void sendAmplifierLinks(ServerPlayer viewer, AmplifierLinksPayload message) {
        if (viewer.connection.hasChannel(AmplifierLinksPayload.TYPE)) PacketDistributor.sendToPlayer(viewer, message);
    }

    private static void remove(ServerPlayer owner, Entity anchor) {
        var sources = BY_ANCHOR.get(anchor);
        if (sources == null || sources.remove(owner) == null) return;
        if (sources.isEmpty()) BY_ANCHOR.remove(anchor);
        if (!anchor.isRemoved()) broadcast(owner, anchor, new ShieldDecalsPayload(owner.getUUID(), anchor.getId(), List.of()));
    }

    private static void broadcast(ServerPlayer owner, Entity anchor, ShieldDecalsPayload msg) {
        var level = (net.minecraft.server.level.ServerLevel) anchor.level();
        for (ServerPlayer viewer : level.getChunkSource().chunkMap.getPlayersWatching(anchor)) {
            send(viewer, owner, msg);
        }
        if (anchor instanceof ServerPlayer self) send(self, owner, msg);
    }

    private static void send(ServerPlayer viewer, ServerPlayer owner, ShieldDecalsPayload msg) {
        if (viewer != owner && viewer.connection.hasChannel(ShieldDecalsPayload.TYPE)) {
            PacketDistributor.sendToPlayer(viewer, msg);
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            UUID id = player.getUUID();
            markDirty(player, com.gytrinket.gytrinket.core.shield.ShieldManager.getCurrentShield(id),
                    com.gytrinket.gytrinket.core.shield.ShieldManager.getMaxShield(id));
        }
    }

    @SubscribeEvent
    public static void startTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        var sources = BY_ANCHOR.get(event.getTarget());
        if (sources != null) sources.forEach((owner, msg) -> send(viewer, owner, msg));
        var links = AMPLIFIER_LINKS_BY_ANCHOR.get(event.getTarget());
        if (links != null) sendAmplifierLinks(viewer, links);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayer owner) {
            pending.remove(owner);
            var ownedLinks = AMPLIFIER_LINKS_BY_OWNER.remove(owner);
            if (ownedLinks != null) {
                for (var entry : ownedLinks.entrySet()) {
                    Entity anchor = entry.getKey();
                    AMPLIFIER_LINKS_BY_ANCHOR.remove(anchor, entry.getValue());
                    if (!anchor.isRemoved()) {
                        broadcastAmplifierLinks(anchor, new AmplifierLinksPayload(anchor.getId(), List.of()));
                    }
                }
            }
            var anchors = BY_OWNER.remove(owner);
            if (anchors != null) for (Entity anchor : anchors) remove(owner, anchor);
        }
        if (AMPLIFIER_LINKS_BY_ANCHOR.remove(entity) != null) {
            var it = AMPLIFIER_LINKS_BY_OWNER.values().iterator();
            while (it.hasNext()) {
                var map = it.next();
                map.remove(entity);
                if (map.isEmpty()) it.remove();
            }
        }
        var sources = BY_ANCHOR.remove(entity);
        if (sources != null) for (ServerPlayer owner : sources.keySet()) {
            Set<Entity> anchors = BY_OWNER.get(owner);
            if (anchors != null && anchors.remove(entity) && anchors.isEmpty()) BY_OWNER.remove(owner);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        pending.clear();
        sending.clear();
        BY_OWNER.clear();
        BY_ANCHOR.clear();
        AMPLIFIER_LINKS_BY_OWNER.clear();
        AMPLIFIER_LINKS_BY_ANCHOR.clear();
    }
}
