package com.gytrinket.shared.crafting;

import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/** Regression cases for normal / expensive recipe variant selection. */
public final class RecipeVariantRulesRegression {
    private RecipeVariantRulesRegression() {}

    public static void run() {
        ResourceLocation normal = ResourceLocation.fromNamespaceAndPath("gytrinket", "shield_gy");
        ResourceLocation expensive = ResourceLocation.fromNamespaceAndPath("gytrinket", "shield_gy_expensive");
        ResourceLocation lone = ResourceLocation.fromNamespaceAndPath("gytrinket", "pool_refund");
        ResourceLocation otherNamespace = ResourceLocation.fromNamespaceAndPath("othermod", "shield_gy_expensive");

        check(expensive.equals(RecipeVariantRules.expensiveRecipeId(normal)), "expensive id suffix");
        check(otherNamespace.equals(RecipeVariantRules.expensiveRecipeId(
                        ResourceLocation.fromNamespaceAndPath("othermod", "shield_gy"))),
                "expensive id keeps namespace");
        check(RecipeVariantRules.isExpensiveRecipeId(expensive), "expensive id detected");
        check(!RecipeVariantRules.isExpensiveRecipeId(normal), "normal id is not expensive");
        check(!RecipeVariantRules.isExpensiveRecipeId(lone), "custom id is not expensive");

        Set<ResourceLocation> paired = Set.of(normal, expensive);
        check(RecipeVariantRules.isVariantAllowed(normal, paired, false), "normal kept when expensive off");
        check(!RecipeVariantRules.isVariantAllowed(expensive, paired, false), "expensive hidden when expensive off");
        check(!RecipeVariantRules.isVariantAllowed(normal, paired, true), "normal replaced when expensive on");
        check(RecipeVariantRules.isVariantAllowed(expensive, paired, true), "expensive kept when expensive on");

        Set<ResourceLocation> unpaired = Set.of(lone);
        check(RecipeVariantRules.isVariantAllowed(lone, unpaired, false), "lone recipe kept when expensive off");
        check(RecipeVariantRules.isVariantAllowed(lone, unpaired, true), "lone recipe kept when expensive on");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
