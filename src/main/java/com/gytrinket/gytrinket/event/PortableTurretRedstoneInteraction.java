package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRedstone;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.items.PortableTurretPackItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public final class PortableTurretRedstoneInteraction {
    private PortableTurretRedstoneInteraction() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (tryCharge(event)) {
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (tryCharge(event)) {
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            event.setCanceled(true);
        }
    }

    private static boolean tryCharge(PlayerInteractEvent event) {
        Player player = event.getEntity();
        ItemStack held = event.getItemStack();
        if (player.isSpectator() || PortableTurretRedstone.energyPerItem(held) == 0) {
            return false;
        }

        // 构造体不会被原版交互射线选中，因此只在手持红石时查找炮台。
        Vec3 eyes = player.getEyePosition();
        Vec3 reach = eyes.add(player.getLookAngle().scale(player.getAttackRange()));
        Vec3 end = event.getLevel().clip(new ClipContext(eyes, reach, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player)).getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(event.getLevel(), player, eyes, end,
                new AABB(eyes, end).inflate(1.0D),
                entity -> entity instanceof TurretConstructEntity turret && PortableTurretRedstone.canUse(turret),
                0.0F);
        if (hit == null) {
            return false;
        }

        if (!event.getLevel().isClientSide) {
            TurretConstructEntity turret = (TurretConstructEntity) hit.getEntity();
            int accepted = PortableTurretRedstone.insert(turret, held, 1, false);
            if (accepted > 0) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(accepted);
                }
            }
            player.displayClientMessage(Component.translatable("message.gytrinket.portable_turret.redstone_energy",
                    PortableTurretPackItem.formatHp((float) turret.getRedstoneEnergy()), PortableTurretRedstone.CAPACITY), true);
        }
        return true;
    }
}
