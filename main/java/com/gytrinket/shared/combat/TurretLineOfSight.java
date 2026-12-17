package com.gytrinket.shared.combat;

import com.gytrinket.platform.CombatPlatform;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class TurretLineOfSight {
    private static final int MAX_BLOCKS = 5;

    private TurretLineOfSight() {}

    public static boolean canSee(Entity turret, Vec3 from, Vec3 to) {
        Level level = CombatPlatform.level(turret);
        ClipContext ray = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, turret);
        int[] blocked = {0};
        return BlockGetter.traverseBlocks(from, to, ray, (context, pos) -> {
            if (!level.hasChunkAt(pos)) {
                return Boolean.FALSE;
            }
            var state = level.getBlockState(pos);
            if (context.getBlockShape(state, level, pos).clip(from, to, pos) != null && ++blocked[0] > MAX_BLOCKS) {
                return Boolean.FALSE;
            }
            return null;
        }, context -> Boolean.TRUE);
    }
}
