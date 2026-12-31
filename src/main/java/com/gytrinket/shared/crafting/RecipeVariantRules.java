package com.gytrinket.shared.crafting;

import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/**
 * 昂贵配方变体选择规则（服务端过滤、客户端显示与升级配方查找共用）。
 * <p>
 * 昂贵版本配方以 {@code <原配方ID>_expensive} 命名，与普通配方成对存在：
 * 启用昂贵配方时普通配方失效、昂贵配方生效；关闭时相反。没有昂贵兄弟配方的普通配方始终有效。
 */
public final class RecipeVariantRules {

    public static final String EXPENSIVE_SUFFIX = "_expensive";

    private RecipeVariantRules() {}

    public static boolean isExpensiveRecipeId(ResourceLocation id) {
        return id.getPath().endsWith(EXPENSIVE_SUFFIX);
    }

    public static ResourceLocation expensiveRecipeId(ResourceLocation id) {
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + EXPENSIVE_SUFFIX);
    }

    /**
     * 按昂贵配方开关判断某个配方 ID 是否属于当前启用的变体（不考虑合成禁用）。
     *
     * @param allRecipeIds 数据包中实际存在的全部配方 ID，用于判断普通配方是否存在昂贵兄弟配方
     */
    public static boolean isVariantAllowed(ResourceLocation id, Set<ResourceLocation> allRecipeIds, boolean expensiveEnabled) {
        if (isExpensiveRecipeId(id)) {
            return expensiveEnabled;
        }
        return !expensiveEnabled || !allRecipeIds.contains(expensiveRecipeId(id));
    }
}
