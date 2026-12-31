package com.gytrinket.gytrinket.core.projectile;

import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.AbstractArrow;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.network.NetworkHandler;
import com.gytrinket.gytrinket.network.packet.ConstructShotMessage.Kind;
import com.gytrinket.gytrinket.network.packet.ConstructShotMessage.Update;
import com.gytrinket.gytrinket.network.packet.ConstructShotMessage;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBullet;
import com.gytrinket.gytrinket.core.entity.construct.turret.TurretMissileEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import java.util.List;
import java.util.Map;

/** 一次维度更新内集中结算弹道。新发射的弹下一刻才移动，命中触发的额外发射不会修改遍历中的列表。 */
@Mod.EventBusSubscriber(modid = "gytrinket")
public final class ConstructShotBatch {
    private static final Map<ServerLevel, ConstructShotBatch> LEVELS = new IdentityHashMap<>();
    private static final String INTERCEPTOR_ARROW = "gytrinketInterceptorArrow";
    private final List<Projectile> registered = new ArrayList<>();
    private final List<ConstructShot> active = new ArrayList<>();
    private final List<ConstructShot> pending = new ArrayList<>();
    private final List<Update> updates = new ArrayList<>();

    private final Map<UUID, MultipartHitScan.PathCandidates> candidates = new HashMap<>();
    private final Map<UUID, MultipartHitScan.PathCandidates> muzzleScans = new HashMap<>();
    private long muzzleTick = Long.MIN_VALUE;
    private Long2IntOpenHashMap interceptionEffects;
    private long effectTick;

    /** 统计本刻同一小片空间内的拦截火花。只影响表现，不参与目标选择或削伤。 */
    public static boolean fullInterceptionEffect(ServerLevel level, Vec3 hit) {
        var batch = LEVELS.computeIfAbsent(level, ignored -> new ConstructShotBatch());
        long tick = level.getGameTime();
        if (batch.interceptionEffects == null) batch.interceptionEffects = new Long2IntOpenHashMap();
        if (batch.effectTick != tick) {
            batch.interceptionEffects.clear();
            batch.effectTick = tick;
        }
        long cell = BlockPos.asLong(Mth.floor(hit.x * 0.5), Mth.floor(hit.y * 0.5), Mth.floor(hit.z * 0.5));
        return batch.interceptionEffects.addTo(cell, 1) < 3;
    }

    private SalvoQueries salvo;
    private long salvoTick;

    public static SalvoQueries salvo(ServerLevel level) {
        var batch = LEVELS.computeIfAbsent(level, ignored -> new ConstructShotBatch());
        long tick = level.getGameTime();
        if (batch.salvo == null || batch.salvoTick != tick) {
            batch.salvo = new SalvoQueries(level);
            batch.salvoTick = tick;
        }
        return batch.salvo;
    }

    /** 小批量继续用原版查询。大量在途弹会让每台炮台反复扫描整段弹群。 */
    @Nullable
    public static List<Entity> turretContacts(ServerLevel level, TurretConstructEntity turret,
                                               AABB box, Predicate<? super Entity> predicate) {
        var batch = LEVELS.get(level);
        if (batch == null || batch.registered.size() < 32 || box.getSize() > 8) return null;
        var neighbors = salvo(level).neighbors(box);
        var contacts = new ArrayList<Entity>();
        for (Entity other : neighbors) {
            if (other != turret && !other.isRemoved() && box.intersects(other.getBoundingBox())
                    && predicate.test(other)) contacts.add(other);
        }
        return contacts;
    }

    private ConstructShot advancing;
    private AABB interceptArea;
    private List<Projectile> incoming;

    // 仅在维度末尾推进弹道的循环中共享粗筛。实体移动阶段的炮口和主动选敌仍查实时位置。
    public static List<Projectile> interceptionCandidates(ServerLevel level, DroneBullet bullet, AABB sweep) {
        var batch = LEVELS.get(level);
        if (batch == null || batch.advancing != bullet) return scanIncoming(level, sweep);
        AABB area = batch.interceptArea;
        if (area == null || area.minX > sweep.minX || area.maxX < sweep.maxX
                || area.minY > sweep.minY || area.maxY < sweep.maxY
                || area.minZ > sweep.minZ || area.maxZ < sweep.maxZ) {
            batch.interceptArea = sweep.inflate(5.0);
            batch.incoming = scanIncoming(level, batch.interceptArea);
        }
        return batch.incoming;
    }

    private static List<Projectile> scanIncoming(ServerLevel level, AABB box) {
        return level.getEntitiesOfClass(Projectile.class, box,
                p -> !(p instanceof DroneBullet || p instanceof TurretMissileEntity));
    }

    private final LongOpenHashSet loadedChunks = new LongOpenHashSet();

    private ConstructShotBatch() {}

    /** 只给正在更新的批量弹复用候选。独立生成的弹与其他范围伤害仍实时查询。 */
    @Nullable
    public static MultipartHitScan.PathCandidates waveCandidates(ServerLevel level, ConstructShot shot) {
        ConstructShotBatch batch = LEVELS.get(level);
        return batch != null && batch.advancing == shot ? batch.candidates.get(shot.commanderId()) : null;
    }

    /** 出膛扫掠发生在实体更新中。只共享同主同刻的粗筛，弹幕推进时另取最新快照。 */
    @Nullable
    public static MultipartHitScan.PathCandidates muzzleCandidates(ServerLevel level, ConstructShot shot) {
        UUID commander = shot.commanderId();
        if (commander == null) return null;
        var batch = LEVELS.computeIfAbsent(level, ignored -> new ConstructShotBatch());
        long tick = level.getGameTime();
        if (batch.muzzleTick != tick) {
            batch.muzzleScans.clear();
            batch.muzzleTick = tick;
        }
        var scan = batch.muzzleScans.get(commander);
        if (scan == null) {
            scan = new MultipartHitScan.PathCandidates(level, commander);
            batch.muzzleScans.put(commander, scan);
        }
        return scan;
    }

    static void launch(ConstructShot shot) {
        if (shot.getLevel() instanceof ServerLevel level && !shot.isRemoved()) {
            LEVELS.computeIfAbsent(level, ignored -> new ConstructShotBatch()).pending.add(shot);
        }
    }

    /** 只标记拦截机发射的箭。普通箭不需要读取 NBT 或查询区块。 */
    public interface InterceptorArrow {
        void gytrinket$markInterceptor();
    }

    public static void launchInterceptorArrow(ServerLevel level, AbstractArrow arrow) {
        if (!level.isPositionEntityTicking(arrow.blockPosition())) {
            arrow.discard();
            return;
        }
        ((InterceptorArrow) arrow).gytrinket$markInterceptor();
        arrow.getPersistentData().putBoolean(INTERCEPTOR_ARROW, true);
        if (level.addFreshEntity(arrow)) track(level, arrow);
    }

    private static void track(ServerLevel level, Projectile shot) {
        LEVELS.computeIfAbsent(level, ignored -> new ConstructShotBatch()).registered.add(shot);
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getEntity().getClass() != TurretMissileEntity.class) {
            var batch = LEVELS.get(level);
            if (batch != null && batch.salvo != null) batch.salvo.invalidateContacts();
        }
        if (event.getEntity() instanceof Projectile) {
            var batch = LEVELS.get(level);
            if (batch != null) batch.interceptArea = null;
        }
        if (event.getEntity() instanceof net.minecraft.world.entity.LivingEntity) {
            // 同刻新出现的目标也必须能被贴脸命中。
            var batch = LEVELS.get(level);
            if (batch != null) {
                batch.muzzleScans.clear();
                batch.salvo = null;
            }
        } else if (event.getEntity() instanceof ConstructProjectile shot) {
            track(level, shot);
        } else if (event.loadedFromDisk() && event.getEntity() instanceof AbstractArrow arrow
                && arrow.getPersistentData().getBoolean(INTERCEPTOR_ARROW)) {
            // 区块可能在维度末尾清理之前卸载并保存。拦截机箭不在下次读档时续飞。
            event.setCanceled(true);
        }
    }

    /** 实体停止 tick 后自身没有机会清理。加入被取消或 UUID 冲突的实例不应留在表中。 */
    private void checkRegistered(ServerLevel level) {
        if (registered.isEmpty()) return;
        int kept = 0;
        for (int i = 0; i < registered.size(); i++) {
            Projectile shot = registered.get(i);
            if (shot.isRemoved() || shot.getLevel() != level) continue;
            if (!ConstructFlightBoundary.active(level, shot.chunkPosition().x, shot.chunkPosition().z, loadedChunks)) {
                shot.discard();
            } else if (level.getEntity(shot.getId()) == shot) {
                registered.set(kept++, shot);
            }
        }
        if (kept < registered.size()) registered.subList(kept, registered.size()).clear();
        loadedChunks.clear();
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        var batch = LEVELS.get(level);
        if (batch != null) batch.step(level);
    }

    private void step(ServerLevel level) {
        muzzleScans.clear();
        salvo = null;
        checkRegistered(level);
        if (active.isEmpty() && pending.isEmpty()) return;
        boolean sync = !level.players().isEmpty();
        int kept = 0;
        try {
            for (ConstructShot shot : active) {
                if (!shot.isRemoved()) {
                    if (shot.getOwner() == null) {
                        shot.discard();
                    } else {
                        shot.tickCount++;
                        UUID owner = shot.commanderId();
                        MultipartHitScan.PathCandidates grid = candidates.get(owner);
                        if (grid == null) {
                            grid = new MultipartHitScan.PathCandidates(level, owner);
                            candidates.put(owner, grid);
                        }
                        advancing = shot;
                        shot.advance(grid, loadedChunks);
                    }
                }
                if (!shot.isRemoved()) {
                    active.set(kept++, shot);
                } else if (sync) {
                    boolean wave = shot.waveLength() > 0;
                    Vec3 vector = wave ? shot.getDeltaMovement().normalize().scale(shot.waveLength()) : Vec3.ZERO;
                    updates.add(new Update(shot.getId(), wave ? Kind.WAVE : Kind.END, shot.position(), vector));
                }
            }
        } finally {
            advancing = null;
            interceptArea = null;
            incoming = null;
            candidates.clear();
        }
        if (kept < active.size()) active.subList(kept, active.size()).clear();
        for (ConstructShot shot : pending) {
            if (shot.isRemoved()) continue;
            if (!ConstructFlightBoundary.active(level, shot.chunkPosition().x, shot.chunkPosition().z, loadedChunks)) {
                shot.discard();
                continue;
            }
            active.add(shot);
            if (sync) {
                Kind kind = shot instanceof ExplosiveProjectile ? Kind.SHELL
                        : shot.getOwner() instanceof TurretConstructEntity ? Kind.CANNON : Kind.BULLET;
                updates.add(new Update(shot.getId(), kind, shot.position(), shot.getDeltaMovement()));
            }
        }
        loadedChunks.clear();
        pending.clear();
        if (updates.isEmpty()) return;
        for (ServerPlayer viewer : level.players()) send(level, viewer);
        updates.clear();
    }

    private void send(ServerLevel level, ServerPlayer viewer) {
        if (viewer.connection == null || viewer.connection.getConnection() == null
                || !viewer.connection.getConnection().isConnected()) return;
        List<Update> nearby = null;
        for (Update update : updates) {
            // 发射点可能在视距外，留出炮台子弹的飞行距离。无需跟踪每个弹体的观察者。
            if (viewer.position().distanceToSqr(update.position()) > 192.0 * 192.0) continue;
            if (nearby == null) nearby = new ArrayList<>(Math.min(updates.size(), ConstructShotMessage.MAX_COUNT));
            nearby.add(update);
            if (nearby.size() == ConstructShotMessage.MAX_COUNT) {
                NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> viewer),
                        new ConstructShotMessage(level.dimension().location(), nearby));
                nearby.clear();
            }
        }
        if (nearby != null && !nearby.isEmpty()) {
            NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> viewer),
                    new ConstructShotMessage(level.dimension().location(), nearby));
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LEVELS.clear();
    }
}
