package com.gytrinket.portableturret;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;

/** Deploys a new or packed turret while preserving its upgrades and health. */
public class PortableTurretPackItem extends Item {

    public static final String TAG_HEALTH = "portable_turret_health";
    public static final String TAG_MAX_HEALTH = "portable_turret_max_health";
    private static final String TAG_UPGRADES = "Upgrades";

    public PortableTurretPackItem(Properties properties) {
        super(properties);
    }

    // ===== 生命值存储与修复工具 =====

    public static boolean hasStoredHealth(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return false;
        }
        CompoundTag tag = data.copyTag();
        return tag.contains(TAG_HEALTH) && tag.contains(TAG_MAX_HEALTH);
    }

    public static float getStoredHealth(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0.0F;
        }
        return data.copyTag().getFloat(TAG_HEALTH);
    }

    public static float getStoredMaxHealth(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0.0F;
        }
        return data.copyTag().getFloat(TAG_MAX_HEALTH);
    }

    public static boolean isTurretDamaged(ItemStack stack) {
        return getRepairHealth(stack) != null;
    }

    public record RepairHealth(float current, float max) {}

    @Nullable
    public static RepairHealth getRepairHealth(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof PortableTurretPackItem)) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        float current = tag.getFloat(TAG_HEALTH);
        float max = tag.getFloat(TAG_MAX_HEALTH);
        return PortableTurretRepairMath.isDamaged(tag.contains(TAG_HEALTH) && tag.contains(TAG_MAX_HEALTH), current, max)
                ? new RepairHealth(current, max) : null;
    }

    public static boolean canFurnaceRepair(ItemStack stack) {
        return isTurretDamaged(stack);
    }

    public static void setHealthData(ItemStack stack, float health, float maxHealth) {
        float safeMax = Math.max(1.0F, maxHealth);
        float safeHealth = Math.max(0.5F, Math.min(safeMax, health));
        if (!PortableTurretRepairMath.isDamaged(true, safeHealth, safeMax)) {
            setFullHealth(stack);
            return;
        }
        CustomData existing = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = existing != null ? existing.copyTag() : new CompoundTag();
        tag.putFloat(TAG_HEALTH, safeHealth);
        tag.putFloat(TAG_MAX_HEALTH, safeMax);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static void setFullHealth(ItemStack stack) {
        CustomData existing = stack.get(DataComponents.CUSTOM_DATA);
        if (existing == null) {
            return;
        }
        CompoundTag tag = existing.copyTag();
        tag.remove(TAG_HEALTH);
        tag.remove(TAG_MAX_HEALTH);
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    public static ItemStack createFromTurret(PortableTurret turret) {
        ItemStack stack = new ItemStack(PortableTurretMod.PORTABLE_TURRET_PACK.get());
        CompoundTag upgrades = turret.saveUpgrades();
        if (!upgrades.isEmpty()) {
            CompoundTag tag = new CompoundTag();
            tag.put(TAG_UPGRADES, upgrades);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        float maxHealth = Math.max(1.0F, turret.getMaxHealth());
        float currentHealth = Math.max(0.5F, Math.min(maxHealth, turret.getHealth()));
        setHealthData(stack, currentHealth, maxHealth);
        return stack;
    }

    // ===== 右键方块部署便携炮台 =====

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        BlockPos clickedPos = context.getClickedPos();
        Direction face = context.getClickedFace();
        BlockState clickedState = level.getBlockState(clickedPos);
        BlockPos spawnPos = clickedState.canBeReplaced() ? clickedPos : clickedPos.relative(face);

        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        ItemStack stack = context.getItemInHand();
        InteractionHand hand = context.getHand();

        PortableTurret turret = new PortableTurret(PortableTurretMod.TURRET.get(), level);
        turret.setOwnerUUID(player.getUUID());
        turret.loadUpgrades(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(TAG_UPGRADES));

        double spawnX = spawnPos.getX() + 0.5D;
        double spawnY = spawnPos.getY() + (face == Direction.DOWN ? 0.05D : 0.02D);
        double spawnZ = spawnPos.getZ() + 0.5D;
        float initialYaw = Mth.wrapDegrees(player.getYRot());
        turret.moveTo(spawnX, spawnY, spawnZ, initialYaw, 0.0F);
        turret.setBaseYaw(initialYaw);
        turret.setYHeadRot(initialYaw);
        turret.yBodyRot = initialYaw;
        turret.yHeadRot = initialYaw;

        // 恢复包装记录的生命值（全新或满血时按最新最大生命值满血部署）
        boolean hasStored = hasStoredHealth(stack);
        float deployHealth = PortableTurretRepairMath.computeDeployHealth(
                hasStored,
                hasStored ? getStoredHealth(stack) : 0.0F,
                hasStored ? getStoredMaxHealth(stack) : 0.0F,
                turret.getMaxHealth());
        turret.setHealth(deployHealth);

        if (!level.getWorldBorder().isWithinBounds(turret.getBoundingBox()) || !level.addFreshEntity(turret)) {
            return InteractionResult.FAIL;
        }

        level.playSound(null, spawnX, spawnY, spawnZ,
                PortableTurretMod.TURRET_RELOAD.get(), SoundSource.PLAYERS, 0.75F, 0.92F);
        level.playSound(null, spawnX, spawnY, spawnZ,
                SoundEvents.COPPER_PLACE, SoundSource.PLAYERS, 0.85F, 1.05F);

        replaceHeldItem(player, hand, stack, new ItemStack(PortableTurretMod.EMPTY_PORTABLE_TURRET_PACK.get()));

        player.displayClientMessage(
                Component.translatable("message.portable_turret.deployed",
                        formatHp(deployHealth), formatHp(turret.getMaxHealth()))
                        .withStyle(ChatFormatting.GOLD),
                true);

        return InteractionResult.CONSUME;
    }

    // ===== 生命值进度条显示（背包与熔炉内实时可见） =====

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return isTurretDamaged(stack);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        if (!isTurretDamaged(stack)) {
            return 13;
        }
        float max = Math.max(1.0F, getStoredMaxHealth(stack));
        float ratio = Mth.clamp(getStoredHealth(stack) / max, 0.0F, 1.0F);
        return Math.round(ratio * 13.0F);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float max = Math.max(1.0F, getStoredMaxHealth(stack));
        float ratio = isTurretDamaged(stack) ? Mth.clamp(getStoredHealth(stack) / max, 0.0F, 1.0F) : 1.0F;
        return Mth.hsvToRgb(ratio / 3.0F, 1.0F, 1.0F);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        if (isTurretDamaged(stack)) {
            tooltip.add(Component.translatable("tooltip.portable_turret.portable_turret_pack.health",
                    formatHp(getStoredHealth(stack)), formatHp(getStoredMaxHealth(stack)))
                    .withStyle(ChatFormatting.YELLOW));
            tooltip.add(Component.translatable("tooltip.portable_turret.portable_turret_pack.repair_hint")
                    .withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.add(Component.translatable("tooltip.portable_turret.portable_turret_pack.health_full")
                    .withStyle(ChatFormatting.GREEN));
        }
        tooltip.add(Component.translatable("tooltip.portable_turret.portable_turret_pack.usage")
                .withStyle(ChatFormatting.GRAY));
        CompoundTag upgrades = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(TAG_UPGRADES);
        int modules = upgrades.getInt("Modules");
        appendModule(tooltip, modules, PortableTurret.WAR_MACHINE, PortableTurretMod.TURRET_WAR_MACHINE_MODULE.get());
        appendModule(tooltip, modules, PortableTurret.POINT_DEFENSE, PortableTurretMod.TURRET_POINT_DEFENSE_MODULE.get());
        appendModule(tooltip, modules, PortableTurret.COUNTER_ARTILLERY, PortableTurretMod.TURRET_COUNTER_ARTILLERY_MODULE.get());
        int redstone = upgrades.getInt("RedstoneBlocks");
        int copper = upgrades.getInt("CopperBlocks");
        if (redstone > 0 || copper > 0) {
            tooltip.add(Component.translatable("tooltip.portable_turret.materials", redstone, copper).withStyle(ChatFormatting.GRAY));
        }
        if (upgrades.getBoolean("Regeneration")) {
            tooltip.add(Component.translatable("tooltip.portable_turret.regeneration").withStyle(ChatFormatting.GRAY));
        }
    }

    private static void appendModule(List<Component> tooltip, int modules, int flag, Item item) {
        if ((modules & flag) != 0) {
            tooltip.add(item.getDescription().copy().withStyle(ChatFormatting.GRAY));
        }
    }

    static void replaceHeldItem(Player player, InteractionHand hand, ItemStack held, ItemStack replacement) {
        if (held.getCount() == 1) {
            player.setItemInHand(hand, replacement);
        } else {
            held.shrink(1);
            if (!player.getInventory().add(replacement)) {
                player.drop(replacement, false);
            }
        }
    }

    static String formatDamage(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    public static String formatHp(float value) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0.0F, value));
    }
}
