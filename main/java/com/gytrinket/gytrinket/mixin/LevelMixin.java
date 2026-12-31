package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

/** 孤岛时间与光照，以及大规模齐射时炮台的物理查询。 */
@Mixin(Level.class)
public abstract class LevelMixin {
    /** 仅使用炮台物理查询的粗筛结果，碰撞、跨步、载具、挤压和推挤仍由原版处理。 */
    @Inject(method = "getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;",
            at = @At("HEAD"), cancellable = true)
    private void gytrinket$turretContacts(Entity except, AABB box, Predicate<? super Entity> predicate,
                                          CallbackInfoReturnable<List<Entity>> cir) {
        if (except instanceof TurretConstructEntity turret && turret.isCheckingContacts()
                && (Object) this instanceof ServerLevel server) {
            var contacts = ConstructShotBatch.turretContacts(server, turret, box, predicate);
            if (contacts != null) cir.setReturnValue(contacts);
        }
    }

    @Inject(method = "getSkyDarken", at = @At("HEAD"), cancellable = true)
    private void gytrinket$islandSkyDarken(CallbackInfoReturnable<Integer> cir) {
        Level level = (Level) (Object) this;
        if (level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            cir.setReturnValue(8);
        }
    }

    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void gytrinket$islandDayTime(CallbackInfoReturnable<Long> cir) {
        Level level = (Level) (Object) this;
        if (level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            cir.setReturnValue(16000L);
        }
    }
}
