package com.gytrinket.gytrinket.mixin;

import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Projectile.class)
public interface ProjectileOwnerAccessor {
    @Accessor("leftOwner")
    void gytrinket$setLeftOwner(boolean leftOwner);
}
