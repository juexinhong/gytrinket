package com.gytrinket.gytrinket.items;

import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretManager;
import com.gytrinket.gytrinket.core.entity.construct.turret.PortableTurretRepairMath;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretVariantManager;
import com.gytrinket.gytrinket.core.sound.ModSounds;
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

/**
 * 便携炮台包装。
 * <p>
 * 手持右键方块后在目标位置部署一台独立的便携炮台，自身变为空便携炮台包装：
 * <ul>
 *   <li>无视构造体数量上限且不计入构造体数量管理；</li>
 *   <li>享受玩家全部模块属性与炮台变种增益，并免疫构造体自伤；</li>
 *   <li>体型增大 50%，固定在原位并推开接触的生物。</li>
 *   <li>不会被缔造销毁，也不受待机阵列影响；</li>
 *   <li>收回后记录当前生命值，可在熔炉中燃烧修复，或在工作台与炮台零件合成回满。</li>
 * </ul>
 */
public class PortableTurretPackItem extends Item {

    public static final String TAG_HEALTH = "portable_turret_health";
    public static final String TAG_MAX_HEALTH = "portable_turret_max_health";
    private static final String TAG_REDSTONE_ENERGY = "portable_turret_redstone_energy";
    public static final String TURRET_INSTANCE_KEY = "gytrinket:turret_module";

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
        if (!tag.contains(TAG_HEALTH) || !tag.contains(TAG_MAX_HEALTH)) return null;
        float max = tag.getFloat(TAG_MAX_HEALTH);
        float current = normalizePackHealth(stack, tag.getFloat(TAG_HEALTH), max);
        return current < max ? new RepairHealth(current, max) : null;
    }

    private static float normalizePackHealth(ItemStack stack, float health, float max) {
        // 永恒炮台收起时连小数生命也原样保留，不套用普通包装的 0.5 下限和满血容差。
        if (stack.is(ModItems.ETERNAL_TURRET.get()) && health > 0 && health < max) return health;
        return PortableTurretRepairMath.computeDeployHealth(true, health, max, max);
    }

    public static boolean canFurnaceRepair(ItemStack stack) {
        return isTurretDamaged(stack);
    }

    public static void setHealthData(ItemStack stack, float health, float maxHealth) {
        float safeMax = Math.max(1.0F, maxHealth);
        float safeHealth = normalizePackHealth(stack, health, safeMax);
        if (safeHealth >= safeMax) {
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

    public static void copyStoredState(ItemStack pack, ItemStack result) {
        CustomData data = pack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return;
        CompoundTag stored = data.copyTag();
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> {
            for (String key : List.of(TAG_HEALTH, TAG_MAX_HEALTH, TAG_REDSTONE_ENERGY)) {
                if (stored.contains(key)) tag.put(key, stored.get(key).copy());
            }
        });
    }

    public static ItemStack createFromTurret(TurretConstructEntity turret) {
        ItemStack stack = new ItemStack(turret.isEternal()
                ? ModItems.ETERNAL_TURRET.get() : ModItems.PORTABLE_TURRET_PACK.get());
        setHealthData(stack, turret.getHealth(), turret.getMaxHealth());
        if (turret.getRedstoneEnergy() > 0.0D) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack,
                    tag -> tag.putDouble(TAG_REDSTONE_ENERGY, turret.getRedstoneEnergy()));
        }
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

        TurretConstructEntity turret = new TurretConstructEntity(ModEntities.TURRET_CONSTRUCT.get(), level);
        turret.setOwnerUUID(player.getUUID());
        turret.setInstanceKey(TURRET_INSTANCE_KEY);
        turret.setPortable(true);
        turret.setEternal(stack.is(ModItems.ETERNAL_TURRET.get()));
        CustomData packData = stack.get(DataComponents.CUSTOM_DATA);
        if (packData != null) {
            turret.setRedstoneEnergy(packData.copyTag().getDouble(TAG_REDSTONE_ENERGY));
        }
        turret.setVariantFlags(TurretVariantManager.getVariantFlags(player.getUUID()));

        double spawnX = spawnPos.getX() + 0.5D;
        double spawnY = spawnPos.getY() + (face == Direction.DOWN ? 0.05D : 0.02D);
        double spawnZ = spawnPos.getZ() + 0.5D;
        float initialYaw = Mth.wrapDegrees(player.getYRot());
        turret.moveTo(spawnX, spawnY, spawnZ, initialYaw, 0.0F);
        turret.setBaseYaw(initialYaw);
        turret.setYHeadRot(initialYaw);
        turret.yBodyRot = initialYaw;
        turret.yHeadRot = initialYaw;

        // 实时应用归属者的全部模块增益（生命、伤害、攻速、体型等）
        turret.refreshConstructAttributes();

        // 恢复包装记录的生命值（全新或满血时按最新最大生命值满血部署）
        RepairHealth stored = getRepairHealth(stack);
        float deployHealth = stored == null ? turret.getMaxHealth() : Math.min(stored.current(), turret.getMaxHealth());
        turret.setHealth(deployHealth);

        turret.startDeploymentFall();
        if (!level.addFreshEntity(turret)) {
            return InteractionResult.FAIL;
        }
        PortableTurretManager.register(turret);

        level.playSound(null, spawnX, spawnY, spawnZ,
                ModSounds.TURRET_RELOAD.get(), SoundSource.PLAYERS, 0.75F, 0.92F);
        level.playSound(null, spawnX, spawnY, spawnZ,
                SoundEvents.COPPER_PLACE, SoundSource.PLAYERS, 0.85F, 1.05F);

        // 变为「空便携炮台包装」
        ItemStack emptyPack = new ItemStack(ModItems.EMPTY_PORTABLE_TURRET_PACK.get());
        if (stack.getCount() <= 1) {
            player.setItemInHand(hand, emptyPack);
        } else {
            stack.shrink(1);
            if (!player.getInventory().add(emptyPack)) {
                player.drop(emptyPack, false);
            }
        }

        player.displayClientMessage(
                Component.translatable("message.gytrinket.portable_turret.deployed",
                        formatHp(deployHealth), formatHp(turret.getMaxHealth()))
                        .withStyle(ChatFormatting.GOLD),
                true);

        return InteractionResult.CONSUME;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return stack.is(ModItems.ETERNAL_TURRET.get()) || super.isFoil(stack);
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
            tooltip.add(Component.translatable("tooltip.gytrinket.portable_turret_pack.health",
                    formatHp(getStoredHealth(stack)), formatHp(getStoredMaxHealth(stack)))
                    .withStyle(ChatFormatting.YELLOW));
            tooltip.add(Component.translatable("tooltip.gytrinket.portable_turret_pack.repair_hint")
                    .withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.add(Component.translatable("tooltip.gytrinket.portable_turret_pack.health_full")
                    .withStyle(ChatFormatting.GREEN));
        }
        if (stack.is(ModItems.ETERNAL_TURRET.get())) {
            tooltip.add(Component.translatable("tooltip.gytrinket.eternal_turret.wrecked").withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("tooltip.gytrinket.eternal_turret.repair").withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable("tooltip.gytrinket.eternal_turret.retrieve").withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.gytrinket.portable_turret_pack.usage")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.gytrinket.portable_turret_pack.traits")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    public static String formatHp(float value) {
        return String.format(Locale.ROOT, "%.2f", Math.max(0.0F, value));
    }
}
