package com.gytrinket.gytrinket.blocks;

import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusBossEntity;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * 蓝龙召唤信标方块实体：管理激活蓄能脉冲、蓝龙从视野外高空入场以及战后自动复位。
 */
public class GlaucusSummonBeaconBlockEntity extends BlockEntity {

    public static final int SUMMON_CHARGE_TICKS = 35;
    public static final int RETRACT_TICKS = 35;
    private static final int RESET_COOLDOWN_TICKS = 60;
    private static final double ARENA_CHECK_RADIUS = 165.0D;

    public enum ClientAnimPhase {
        IDLE,
        ACTIVATING,
        RETRACTING
    }

    private int summonCountdown = 0;
    private int resetCooldownTicks = 0;
    private int pollCounter = 0;
    private float approachAngleRad = 0.0F;
    // 仅客户端使用：由 BlockEntity 更新包驱动动画状态机，不依赖提前到达的 BlockState.ACTIVE，
    // 避免新放置信标首次激活时在方块状态包与方块实体包之间跳变出一帧完全激活姿态。
    private ClientAnimPhase clientPhase = ClientAnimPhase.IDLE;
    private long clientPhaseStart;
    private int pendingClientElapsed = -1;
    @Nullable
    private UUID activeBossUuid;
    @Nullable
    private UUID initiatorUuid;

    public GlaucusSummonBeaconBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.GLAUCUS_SUMMON_BEACON.get(), pos, state);
    }

    public boolean tryTrigger(ServerLevel level, Player player) {
        if (this.summonCountdown > 0) {
            player.displayClientMessage(Component.translatable("message.gytrinket.glaucus_summon_in_progress"), true);
            return false;
        }
        GlaucusBossEntity existing = findActiveBoss(level);
        if (existing != null) {
            this.activeBossUuid = existing.getUUID();
            setBeaconActive(level, true);
            player.displayClientMessage(Component.translatable("message.gytrinket.glaucus_already_active"), true);
            level.playSound(null, this.worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.9F, 0.85F);
            setChanged();
            return false;
        }

        // 选取玩家当前视线反方向高空（±25° 微调），确保蓝龙从视野外夜空俯冲入场
        float yawRad = player.getYRot() * Mth.DEG_TO_RAD;
        double lookX = -Math.sin(yawRad);
        double lookZ = Math.cos(yawRad);
        float jitter = (level.random.nextFloat() - 0.5F) * 0.85F;
        this.approachAngleRad = (float) (Math.atan2(-lookZ, -lookX) + jitter);
        this.summonCountdown = SUMMON_CHARGE_TICKS;
        this.resetCooldownTicks = 0;
        this.initiatorUuid = player.getUUID();
        setBeaconActive(level, true);
        setChanged();

        level.playSound(null, this.worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.5F, 1.15F);
        level.playSound(null, this.worldPosition, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.BLOCKS, 1.15F, 1.35F);

        Component notice = Component.translatable("message.gytrinket.glaucus_summon_started");
        for (ServerPlayer nearby : level.getPlayers(p -> p.distanceToSqr(Vec3.atCenterOf(this.worldPosition)) <= 120.0D * 120.0D)) {
            nearby.displayClientMessage(notice, true);
        }
        return true;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GlaucusSummonBeaconBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        if (be.summonCountdown > 0) {
            be.summonCountdown--;
            if (be.summonCountdown == 0) {
                be.spawnGlaucusFromOutsideView(serverLevel);
            }
            be.setChanged();
            return;
        }

        if (be.resetCooldownTicks > 0) {
            be.resetCooldownTicks--;
            if (be.resetCooldownTicks == 0) {
                be.setBeaconActive(serverLevel, false);
                serverLevel.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 1.1F);
            }
            be.setChanged();
            return;
        }

        if (be.activeBossUuid != null || state.getValue(GlaucusSummonBeaconBlock.ACTIVE)) {
            be.pollCounter++;
            if (be.pollCounter >= 20) {
                be.pollCounter = 0;
                GlaucusBossEntity active = be.findActiveBoss(serverLevel);
                if (active == null) {
                    be.activeBossUuid = null;
                    be.resetCooldownTicks = RESET_COOLDOWN_TICKS;
                    be.setChanged();
                } else {
                    be.activeBossUuid = active.getUUID();
                }
            }
        }
    }

    private void spawnGlaucusFromOutsideView(ServerLevel level) {
        Vec3 spawnPos = computeOutOfViewSpawnPos(level, this.worldPosition, this.approachAngleRad);
        GlaucusBossEntity boss = ModEntities.GLAUCUS.get().create(level);
        if (boss == null) {
            this.resetCooldownTicks = RESET_COOLDOWN_TICKS;
            return;
        }

        boss.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0F, 0.0F);
        boss.setPersistenceRequired();

        LivingEntity initiator = resolveInitiator(level);
        boss.startArenaEntrance(Vec3.atBottomCenterOf(this.worldPosition), initiator);

        if (level.addFreshEntity(boss)) {
            this.activeBossUuid = boss.getUUID();
            level.playSound(null, this.worldPosition, SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE, 1.8F, 0.65F);
            level.playSound(null, this.worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.4F, 0.85F);
            level.sendParticles(ParticleTypes.SONIC_BOOM,
                    this.worldPosition.getX() + 0.5D, this.worldPosition.getY() + 2.5D, this.worldPosition.getZ() + 0.5D,
                    1, 0.0D, 0.0D, 0.0D, 0.0D);
        } else {
            this.resetCooldownTicks = RESET_COOLDOWN_TICKS;
        }
        setChanged();
    }

    /**
     * 计算蓝龙的视野外入场出生点：
     * 位于触发者视线后方高空且超出或贴近战场外缘（同时保证落在服务端活跃模拟区块内，不会因区块未 tick 而冻结）。
     */
    public static Vec3 computeOutOfViewSpawnPos(ServerLevel level, BlockPos beaconPos, float angleRad) {
        int simChunks = level.getServer().getPlayerList().getSimulationDistance();
        double maxTickingHoriz = Mth.clamp((simChunks - 1) * 16.0D - 10.0D, 72.0D, 132.0D);
        double spawnY = Math.min(level.getMaxBuildHeight() - 18.0D, beaconPos.getY() + 82.0D);
        double cos = Math.cos(angleRad);
        double sin = Math.sin(angleRad);

        for (double dist = maxTickingHoriz; dist >= 64.0D; dist -= 16.0D) {
            double sx = beaconPos.getX() + 0.5D + cos * dist;
            double sz = beaconPos.getZ() + 0.5D + sin * dist;
            BlockPos checkPos = BlockPos.containing(sx, spawnY, sz);
            if (level.isLoaded(checkPos)) {
                return new Vec3(sx, spawnY, sz);
            }
        }
        return new Vec3(beaconPos.getX() + 0.5D + cos * 64.0D, spawnY, beaconPos.getZ() + 0.5D + sin * 64.0D);
    }

    @Nullable
    private LivingEntity resolveInitiator(ServerLevel level) {
        if (this.initiatorUuid != null) {
            Player player = level.getPlayerByUUID(this.initiatorUuid);
            if (player != null && GlaucusBossEntity.isValidCombatTarget(player, null)) {
                return player;
            }
        }
        Vec3 center = Vec3.atCenterOf(this.worldPosition);
        return level.getNearestPlayer(center.x, center.y, center.z, 110.0D,
                e -> GlaucusBossEntity.isValidCombatTarget(e, null));
    }

    @Nullable
    private GlaucusBossEntity findActiveBoss(ServerLevel level) {
        if (this.activeBossUuid != null) {
            Entity entity = level.getEntity(this.activeBossUuid);
            if (entity instanceof GlaucusBossEntity boss && boss.isAlive()) {
                return boss;
            }
        }
        AABB box = new AABB(this.worldPosition).inflate(ARENA_CHECK_RADIUS);
        List<GlaucusBossEntity> nearby = level.getEntitiesOfClass(GlaucusBossEntity.class, box, LivingEntity::isAlive);
        return nearby.isEmpty() ? null : nearby.get(0);
    }

    private void setBeaconActive(ServerLevel level, boolean active) {
        BlockState current = level.getBlockState(this.worldPosition);
        if (current.getBlock() instanceof GlaucusSummonBeaconBlock
                && current.getValue(GlaucusSummonBeaconBlock.ACTIVE) != active) {
            level.setBlock(this.worldPosition, current.setValue(GlaucusSummonBeaconBlock.ACTIVE, active), Block.UPDATE_ALL);
        }
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        boolean active = getBlockState().getValue(GlaucusSummonBeaconBlock.ACTIVE);
        tag.putBoolean("RelayActive", active);
        tag.putInt("RelayElapsed", active ? Math.max(0, SUMMON_CHARGE_TICKS - this.summonCountdown) : 0);
        return tag;
    }

    private void resolveClientClock() {
        if (this.level == null) {
            return;
        }
        long now = this.level.getGameTime();
        if (this.pendingClientElapsed >= 0) {
            this.clientPhaseStart = now - this.pendingClientElapsed;
            this.pendingClientElapsed = -1;
        }
        if (this.clientPhase == ClientAnimPhase.RETRACTING && now - this.clientPhaseStart >= RETRACT_TICKS) {
            this.clientPhase = ClientAnimPhase.IDLE;
        }
    }

    public ClientAnimPhase clientAnimPhase() {
        resolveClientClock();
        return this.clientPhase;
    }

    public float clientAnimAge(float partialTick) {
        resolveClientClock();
        if (this.level == null || this.clientPhase == ClientAnimPhase.IDLE) {
            return 0.0F;
        }
        return Math.max(0.0F, (this.level.getGameTime() - this.clientPhaseStart) + partialTick);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("SummonCountdown", this.summonCountdown);
        tag.putInt("ResetCooldown", this.resetCooldownTicks);
        tag.putFloat("ApproachAngle", this.approachAngleRad);
        if (this.activeBossUuid != null) {
            tag.putUUID("ActiveBoss", this.activeBossUuid);
        }
        if (this.initiatorUuid != null) {
            tag.putUUID("Initiator", this.initiatorUuid);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("RelayActive")) {
            boolean active = tag.getBoolean("RelayActive");
            int elapsed = Math.max(0, tag.getInt("RelayElapsed"));
            if (active) {
                if (this.clientPhase != ClientAnimPhase.ACTIVATING) {
                    this.clientPhase = ClientAnimPhase.ACTIVATING;
                    if (this.level != null) {
                        this.clientPhaseStart = this.level.getGameTime() - elapsed;
                        this.pendingClientElapsed = -1;
                    } else {
                        this.pendingClientElapsed = elapsed;
                    }
                }
            } else if (this.clientPhase == ClientAnimPhase.ACTIVATING) {
                this.clientPhase = ClientAnimPhase.RETRACTING;
                if (this.level != null) {
                    this.clientPhaseStart = this.level.getGameTime();
                    this.pendingClientElapsed = -1;
                } else {
                    this.pendingClientElapsed = 0;
                }
            } else {
                this.clientPhase = ClientAnimPhase.IDLE;
                this.pendingClientElapsed = -1;
            }
            return;
        }
        this.summonCountdown = Math.max(0, tag.getInt("SummonCountdown"));
        this.resetCooldownTicks = Math.max(0, tag.getInt("ResetCooldown"));
        this.approachAngleRad = tag.getFloat("ApproachAngle");
        this.activeBossUuid = tag.hasUUID("ActiveBoss") ? tag.getUUID("ActiveBoss") : null;
        this.initiatorUuid = tag.hasUUID("Initiator") ? tag.getUUID("Initiator") : null;
    }
}
