package com.gytrinket.gytrinket.core.projectile;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** 点射与反射共用的弹射物快照，保留 TaCZ 等不写入 NBT 的弹道字段。 */
public final class ProjectileSnapshot {
    private final CompoundTag template;
    private final Map<Field, Object> customFields;

    private ProjectileSnapshot(CompoundTag template, Map<Field, Object> customFields) {
        this.template = template;
        this.customFields = customFields;
    }

    public static ProjectileSnapshot capture(Projectile projectile) {
        CompoundTag template = new CompoundTag();
        template.putString("id", EntityType.getKey(projectile.getType()).toString());
        projectile.saveWithoutId(template);
        template.remove("UUID");
        return new ProjectileSnapshot(template, captureCustomFields(projectile));
    }

    @Nullable
    public Projectile restore(Level level) {
        Entity restored = EntityType.loadEntityRecursive(template.copy(), level, entity -> entity);
        if (!(restored instanceof Projectile projectile)) {
            return null;
        }

        for (var entry : customFields.entrySet()) {
            try {
                entry.getKey().set(projectile, copyFieldValue(entry.getValue()));
            } catch (IllegalAccessException | IllegalArgumentException ignored) {
                // 单个模组字段回填失败时继续还原其他字段。
            }
        }
        return projectile;
    }

    private static Map<Field, Object> captureCustomFields(Projectile projectile) {
        Map<Field, Object> snapshot = new LinkedHashMap<>();
        for (Class<?> type = projectile.getClass(); !type.getName().startsWith("net.minecraft."); type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)) {
                    continue;
                }
                try {
                    if (field.trySetAccessible()) {
                        snapshot.put(field, copyFieldValue(field.get(projectile)));
                    }
                } catch (IllegalAccessException | SecurityException ignored) {
                    // 单个模组字段不可读时继续抓取快照。
                }
            }
        }
        return snapshot;
    }

    private static Object copyFieldValue(Object value) {
        if (value instanceof Collection<?> collection) {
            try {
                // 按实际类型复制，以保留 LinkedList 等具有具体类型的弹道字段。
                return collection.getClass().getConstructor(Collection.class).newInstance(collection);
            } catch (ReflectiveOperationException | SecurityException ignored) {
                // 无通用复制构造器的集合沿用原引用。
            }
        }
        return value;
    }
}
