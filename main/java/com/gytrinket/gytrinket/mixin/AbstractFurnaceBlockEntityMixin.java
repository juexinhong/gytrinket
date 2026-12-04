package com.gytrinket.gytrinket.mixin;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRepairMath;
import com.gytrinket.gytrinket.items.PortableTurretPackItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 熔炉缓慢修复受损「便携炮台包装」的生命值：
 * <ul>
 *   <li>输出槽为空时，熔炉消耗燃料并逐刻恢复输入包装的生命值。</li>
 *   <li>中途取出保留已恢复的生命值，修满后自动移入输出槽。</li>
 * </ul>
 */
@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class AbstractFurnaceBlockEntityMixin {

    @Shadow
    protected NonNullList<ItemStack> items;

    @Shadow
    int litTime;

    @Shadow
    int litDuration;

    @Shadow
    int cookingProgress;

    @Shadow
    int cookingTotalTime;

    @Shadow
    protected abstract int getBurnDuration(ItemStack fuel);

    @Inject(method = "serverTick", at = @At("HEAD"), cancellable = true)
    private static void gytrinket$tickPortableTurretRepair(
            Level level, BlockPos pos, BlockState state,
            AbstractFurnaceBlockEntity blockEntity, CallbackInfo ci) {

        AbstractFurnaceBlockEntityMixin self = (AbstractFurnaceBlockEntityMixin) (Object) blockEntity;
        ItemStack input = self.items.get(0);
        PortableTurretPackItem.RepairHealth health = PortableTurretPackItem.getRepairHealth(input);
        if (health == null) {
            return;
        }

        boolean wasLit = self.litTime > 0;
        boolean changed = false;

        if (self.litTime > 0) {
            self.litTime--;
        }

        ItemStack fuel = self.items.get(1);
        boolean outputEmpty = self.items.get(2).isEmpty();

        // 若尚未点燃且存在有效燃料，则消耗 1 份燃料点燃熔炉
        if (outputEmpty && self.litTime <= 0 && !fuel.isEmpty()) {
            int burnDuration = self.getBurnDuration(fuel);
            if (burnDuration > 0) {
                self.litTime = burnDuration;
                self.litDuration = burnDuration;
                if (fuel.hasCraftingRemainingItem()) {
                    self.items.set(1, fuel.getCraftingRemainingItem());
                } else {
                    fuel.shrink(1);
                    if (fuel.isEmpty()) {
                        self.items.set(1, fuel.getCraftingRemainingItem());
                    }
                }
                changed = true;
            }
        }

        if (outputEmpty && self.litTime > 0) {
            float repairedHealth = PortableTurretRepairMath.computeFurnaceStepHealth(health.current(), health.max(), 1);
            PortableTurretPackItem.setHealthData(input, repairedHealth, health.max());
            changed = true;
            self.cookingTotalTime = AbstractFurnaceBlockEntity.BURN_TIME_STANDARD;
            if (PortableTurretRepairMath.isDamaged(true, repairedHealth, health.max())) {
                self.cookingProgress = PortableTurretRepairMath.computeFurnaceProgress(
                        repairedHealth, health.max(), self.cookingTotalTime);
            } else {
                self.cookingProgress = 0;
                self.items.set(2, input);
                self.items.set(0, ItemStack.EMPTY);
            }
        } else if (self.cookingProgress > 0) {
            self.cookingProgress = Math.max(0, self.cookingProgress - AbstractFurnaceBlockEntity.BURN_COOL_SPEED);
            changed = true;
        }

        boolean nowLit = self.litTime > 0;
        if (wasLit != nowLit) {
            changed = true;
            state = state.setValue(AbstractFurnaceBlock.LIT, nowLit);
            level.setBlock(pos, state, 3);
        }

        if (changed) {
            blockEntity.setChanged();
        }

        ci.cancel();
    }
}
