package com.gytrinket.gytrinket.core.crafting;

/**
 * 由 {@code RecipeManagerMixin} 实现：标记服务端 RecipeManager 并启用动态配方过滤。
 * <p>
 * 客户端自己的 RecipeManager 不启用过滤，以便 JEI 能完整读取全部配方对象并在需要时
 * 通过隐藏 / 显示接口即时切换；服务端启用过滤后，所有合成 / 烧炼 / 切石等配方查询
 * 都会按当前配置跳过不应生效的配方。
 */
public interface RecipeFilterAccess {
    void gytrinket$enableRecipeFilter();

    boolean gytrinket$isRecipeFilterEnabled();
}
