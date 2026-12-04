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

/**
 * 弹射物完整快照工具：原版 NBT 模板 + 实际类自定义字段快照。
 * <p>
 * 背景：部分模组弹射物的实体类型声明 {@code noSave} 且没有实现 NBT 存取
 * （典型：TACZ 动能子弹 {@code tacz:bullet}），弹道参数（弹药/枪械 ID、距离伤害序列、
 * 爆炸配置、穿透数、初始位置等）只存在于内存字段：
 * <ul>
 *   <li>只按实体类型新建（{@code type.create()}）得到的是一颗空子弹，伤害为 0，
 *       枪械/弹药 ID 为 null，加入世界编码生成包时直接 NPE；</li>
 *   <li>只按 NBT 还原同样会丢光这些字段，因为原实体根本没把它们写进 NBT。</li>
 * </ul>
 * 因此「克隆一个模组弹射物」必须两步：先用 NBT 模板还原原版实体骨架，
 * 再用反射把非原版类（{@code net.minecraft.*} 之外）的全部实例字段回填。
 * <p>
 * 本类由弹射物点射（复制弹射物）与反射护盾（反弹弹射物）共用：
 * 点射在弹射物加入世界时抓取快照、之后定时还原；反射护盾在反弹瞬间抓取并立即还原。
 * <p>
 * 集合字段回填时做浅拷贝（如 TACZ 子弹的距离伤害序列在命中/脚本改写时会被逐段消费），
 * 复制体与原弹射物共享同一集合会互相污染；其余引用类型直接共享（不可变数据或运行期只读对象）。
 */
public final class ProjectileSnapshot {

    private ProjectileSnapshot() {
    }

    /**
     * 抓取完整 NBT 模板：实体类型 id + {@code saveWithoutId} 结果。
     * <p>
     * 必须移除 UUID：复制体要使用新 UUID，否则 {@code addFreshEntity} 会因 UUID
     * 已存在而静默失败（实体加入世界失败，客户端不可见）。
     */
    public static CompoundTag captureTemplate(Projectile projectile) {
        CompoundTag template = new CompoundTag();
        template.putString("id", EntityType.getKey(projectile.getType()).toString());
        projectile.saveWithoutId(template);
        template.remove("UUID");
        return template;
    }

    /**
     * 由 NBT 模板还原实体（仅原版骨架，模组自定义字段仍需 {@link #applyFields} 回填）。
     *
     * @return 还原出的实体；类型不存在等失败情况返回 null
     */
    @Nullable
    public static Entity restore(Level level, CompoundTag template) {
        return EntityType.loadEntityRecursive(template, level, entity -> entity);
    }

    /**
     * 抓取弹射物实际类的自定义字段快照。
     * <p>
     * 从实际类向上遍历，直到第一个 {@code net.minecraft.*} 父类为止：
     * 原版字段由 NBT 负责，模组字段才需要反射兜底。
     */
    public static Map<String, Object> captureFields(Entity entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        for (Class<?> clazz = entity.getClass(); clazz != null && !clazz.getName().startsWith("net.minecraft."); clazz = clazz.getSuperclass()) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    snapshot.put(field.getName(), field.get(entity));
                } catch (Throwable ignored) {
                    // 单字段读取失败不影响其余字段
                }
            }
        }
        return snapshot;
    }

    /**
     * 将自定义字段快照回填到复制体。
     * <p>
     * 跳过 static / final：static 是类级共享状态，final 字段无法安全改写。
     */
    public static void applyFields(Entity target, Map<String, Object> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        for (Class<?> clazz = target.getClass(); clazz != null && !clazz.getName().startsWith("net.minecraft."); clazz = clazz.getSuperclass()) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) {
                    continue;
                }
                if (!snapshot.containsKey(field.getName())) {
                    continue;
                }
                Object value = snapshot.get(field.getName());
                if (value instanceof Collection<?> collection) {
                    value = copyCollection(collection);
                }
                try {
                    field.setAccessible(true);
                    field.set(target, value);
                } catch (Throwable ignored) {
                    // 单字段写入失败不影响其余字段
                }
            }
        }
    }

    /**
     * 克隆一个弹射物：NBT 模板还原原版骨架 + 反射回填模组自定义字段。
     * <p>
     * 位置、速度、朝向、归属者等由调用方按各自语义设置（反射护盾要改成反弹方向，
     * 点射复制要改成玩家视线方向），本方法只保证「弹道参数与原弹射物一致」。
     *
     * @return 克隆出的实体；不是弹射物、类型无法还原或还原结果不是弹射物时返回 null
     */
    @Nullable
    public static Entity copy(Entity source, Level level) {
        if (!(source instanceof Projectile projectile)) {
            return null;
        }
        CompoundTag template = captureTemplate(projectile);
        Map<String, Object> fields = captureFields(projectile);
        Entity copy = restore(level, template);
        if (copy == null) {
            return null;
        }
        applyFields(copy, fields);
        return copy;
    }

    /**
     * 按原集合的具体类型浅拷贝集合（LinkedList/ArrayList/HashSet 等），
     * 无法拷贝时共享引用（只读集合安全）。
     */
    private static Collection<?> copyCollection(Collection<?> source) {
        try {
            @SuppressWarnings("unchecked")
            Class<? extends Collection<?>> type = (Class<? extends Collection<?>>) source.getClass();
            return type.getConstructor(Collection.class).newInstance(source);
        } catch (Throwable ignored) {
            return source;
        }
    }
}
