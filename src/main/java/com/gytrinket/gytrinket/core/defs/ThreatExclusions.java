package com.gytrinket.gytrinket.core.defs;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;

import java.util.HashSet;
import java.util.Set;

/** Resolve optional entity IDs once per data-pack reload for the targeting hot path. */
public final class ThreatExclusions {
    private static volatile Snapshot current = new Snapshot(Set.of(), Set.of(), Set.of());

    private ThreatExclusions() {}

    public static void reload() {
        Set<String> ids = Set.copyOf(DefsManager.getEntitySet("threat_excluded_entities"));
        current = new Snapshot(ids, resolveTypes(ids), resolveTypes(DefsManager.getEntitySet("dangerous_entities")));
    }

    private static Set<EntityType<?>> resolveTypes(java.util.Collection<String> ids) {
        Set<EntityType<?>> types = new HashSet<>(ids.size());
        for (String id : ids) {
            ResourceLocation key = ResourceLocation.tryParse(id);
            if (key != null) {
                BuiltInRegistries.ENTITY_TYPE.getOptional(key).ifPresent(types::add);
            }
        }
        return Set.copyOf(types);
    }

    public static boolean contains(EntityType<?> type) {
        return current.types().contains(type);
    }

    public static boolean contains(String id) {
        return id != null && current.ids().contains(id);
    }

    /** 排除名单仍有最高优先级，使用者先调用 contains。 */
    public static boolean configuredDangerous(EntityType<?> type) {
        return current.dangerous().contains(type);
    }

    private record Snapshot(Set<String> ids, Set<EntityType<?>> types, Set<EntityType<?>> dangerous) {}
}
