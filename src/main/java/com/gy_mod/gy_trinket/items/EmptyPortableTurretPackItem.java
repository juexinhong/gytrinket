package com.gy_mod.gy_trinket.items;

import com.gy_mod.gy_trinket.core.entity.construct.turret.PortableTurretManager;
import com.gy_mod.gy_trinket.core.entity.construct.turret.TurretConstructEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * 空便携炮台包装。
 * <p>
 * 对着已部署的便携炮台右键使用，可将其收回并重新装入「便携炮台包装」（保留当前生命值）。
 * 无法通过工作台合成恢复为便携炮台包装。
 */
public class EmptyPortableTurretPackItem extends Item {

    private static final double MIN_RETRIEVE_REACH = 5.5D;

    public EmptyPortableTurretPackItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        return tryRetrieveTurret(context.getLevel(), player, context.getHand())
                ? InteractionResult.sidedSuccess(context.getLevel().isClientSide)
                : InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (tryRetrieveTurret(level, player, hand)) {
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
        return InteractionResultHolder.pass(stack);
    }

    private boolean tryRetrieveTurret(Level level, Player player, InteractionHand hand) {
        TurretConstructEntity target = findLookedAtTurret(level, player);
        if (target == null) {
            return false;
        }

        if (!target.isPortable()) {
            if (!level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.gytrinket.portable_turret.only_portable")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            return true;
        }

        if (!player.isCreative()
                && target.getOwnerUUID() != null
                && !target.getOwnerUUID().equals(player.getUUID())) {
            if (!level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.gytrinket.portable_turret.not_owner")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            return true;
        }

        if (level.isClientSide) {
            return true;
        }

        float recordedHp = target.getHealth();
        float recordedMaxHp = target.getMaxHealth();
        ItemStack packed = PortableTurretPackItem.createFromTurret(target);

        PortableTurretManager.unregister(target);
        target.discard();

        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 0.7F, 1.15F);
        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.COPPER_BREAK, SoundSource.PLAYERS, 0.75F, 1.1F);

        ItemStack held = player.getItemInHand(hand);
        if (held.getCount() <= 1) {
            player.setItemInHand(hand, packed);
        } else {
            held.shrink(1);
            if (!player.getInventory().add(packed)) {
                player.drop(packed, false);
            }
        }

        player.displayClientMessage(
                Component.translatable("message.gytrinket.portable_turret.retrieved",
                        PortableTurretPackItem.formatHp(recordedHp),
                        PortableTurretPackItem.formatHp(recordedMaxHp))
                        .withStyle(ChatFormatting.GREEN),
                true);

        return true;
    }

    /**
     * 沿玩家视线发射射线检索目标炮台（构造体 {@code isPickable() == false}，故需显式 AABB 射线相交）。
     * 优先命中便携炮台；若视线上仅命中普通炮台也返回它以便提示玩家。
     */
    @Nullable
    private static TurretConstructEntity findLookedAtTurret(Level level, Player player) {
        double reach = Math.max(MIN_RETRIEVE_REACH, player.getAttributeValue(net.minecraftforge.common.ForgeMod.ENTITY_REACH.get()) + 1.0D);
        Vec3 eyePos = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 endPos = eyePos.add(look.scale(reach));

        AABB searchBox = new AABB(eyePos, endPos).inflate(1.5D);
        List<TurretConstructEntity> turrets = level.getEntitiesOfClass(
                TurretConstructEntity.class, searchBox,
                t -> t.isAlive() && !t.isDeadOrDying() && !t.isRemoved());
        if (turrets.isEmpty()) {
            return null;
        }

        TurretConstructEntity bestPortable = null;
        double bestPortableDistSqr = Double.MAX_VALUE;
        TurretConstructEntity bestNormal = null;
        double bestNormalDistSqr = Double.MAX_VALUE;

        for (TurretConstructEntity turret : turrets) {
            AABB box = turret.getBoundingBox().inflate(0.25D);
            Optional<Vec3> hit = box.contains(eyePos) ? Optional.of(eyePos) : box.clip(eyePos, endPos);
            if (hit.isEmpty()) {
                continue;
            }
            double distSqr = eyePos.distanceToSqr(hit.get());
            if (turret.isPortable()) {
                if (distSqr < bestPortableDistSqr) {
                    bestPortableDistSqr = distSqr;
                    bestPortable = turret;
                }
            } else if (distSqr < bestNormalDistSqr) {
                bestNormalDistSqr = distSqr;
                bestNormal = turret;
            }
        }
        return bestPortable != null ? bestPortable : bestNormal;
    }

    @Override
    public void appendHoverText(ItemStack stack, @javax.annotation.Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.gytrinket.empty_portable_turret_pack.usage")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.gytrinket.empty_portable_turret_pack.no_craft")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
