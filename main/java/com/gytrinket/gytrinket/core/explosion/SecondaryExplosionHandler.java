package com.gytrinket.gytrinket.core.explosion;

import com.gytrinket.gytrinket.core.damage.DamageSourcesCompat;
import com.gytrinket.gytrinket.core.damage.ModDamageTypes;
import com.gytrinket.gytrinket.core.defs.DefsQueries;
import com.gytrinket.gytrinket.core.defs.MechanicValueDefs;
import com.gytrinket.gytrinket.core.entity.construct.HostileTargetManager;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 非爆炸弹射物的命中溅射。仅跟踪本刻实例，不把命中状态写入可被复制或存盘的弹射物 NBT。 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID)
public final class SecondaryExplosionHandler {
    private static final String MECHANIC = "projectile_explosion_items";

    // Forge 旧版在加载注册表键时会启动游戏注册表，按需读取以便独立运行公式回归。
    private static final class ProjectileTags {
        private static final TagKey<EntityType<?>> EXPLOSIVE = TagKey.create(Registry.ENTITY_TYPE_REGISTRY,
                new ResourceLocation(gytrinket.MODID, "explosive_projectiles"));
    }

    private record Impact(ServerLevel level, UUID owner, UUID target, Vec3 center, float damage,
                          Set<UUID> directTargets) {}

    private static final Map<Projectile, Impact> HITS = new IdentityHashMap<>();
    private static final Set<Projectile> EXPLODED = Collections.newSetFromMap(new IdentityHashMap<>());

    // Start 和 Detonate 都可识别。即使原爆炸被护盾等取消，也不能绕过拦截补一次溅射。
    @SubscribeEvent(receiveCanceled = true)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        markExplosive(event);
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        markExplosive(event);
    }

    private static void markExplosive(ExplosionEvent event) {
        if (event.getLevel() instanceof ServerLevel
                && event.getExplosion().getExploder() instanceof Projectile projectile) {
            EXPLODED.add(projectile);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockImpact(ProjectileImpactEvent event) {
        // 同刻穿透实体后撞墙，不能在先前穿过的实体身上补爆。自定义弹道不强制上报碰撞事件。
        if (event.getProjectile().getLevel() instanceof ServerLevel
                && event.getRayTraceResult().getType() == HitResult.Type.BLOCK) {
            HITS.remove(event.getProjectile());
        }
    }

    // 先记录专项增幅后的直击，随后 LOWEST 才乘全局倍率，避免溅射再次放大全局伤害。
    @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
    public static void onLivingHurt(LivingHurtEvent event) {
        DamageSource source = event.getSource();
        if (!(source.getDirectEntity() instanceof Projectile projectile)
                || !(event.getEntity().getLevel() instanceof ServerLevel level)) return;

        // 部分模组自行施加爆炸伤害，不创建原版 Explosion。
        if (source.isExplosion()) {
            EXPLODED.add(projectile);
            return;
        }
        if (event.isCanceled() || ModDamageTypes.typeOf(source) == ModDamageTypes.FINAL_DAMAGE
                || !(source.getEntity() instanceof ServerPlayer owner)
                || projectile.getType().is(ProjectileTags.EXPLOSIVE) || EXPLODED.contains(projectile)) return;

        float damage = event.getAmount();
        if (!Float.isFinite(damage) || damage <= 0) return;
        UUID target = event.getEntity().getUUID();
        Impact previous = HITS.get(projectile);
        // 穿透时采用最后一次命中。枪械可能对同一目标拆分普通/穿甲伤害，保留较大一段。
        if (previous != null && previous.target().equals(target) && previous.damage() >= damage) return;
        // 同刻穿透的所有直击目标均不再吃溅射。
        Set<UUID> directTargets = previous == null ? new HashSet<>(2) : previous.directTargets();
        directTargets.add(target);
        // 部分枪械的弹射物位置仍在枪口，使用命中时的目标中心。
        HITS.put(projectile, new Impact(level, owner.getUUID(), target,
                event.getEntity().getBoundingBox().getCenter(), damage, directTargets));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // 同一刻先直击、后移除、再自爆也只结算原爆炸。跨刻拾取、消亡不会复用旧命中。
        if (!HITS.isEmpty()) {
            var pending = new IdentityHashMap<>(HITS);
            HITS.clear();
            pending.forEach((projectile, hit) -> {
                var reason = projectile.getRemovalReason();
                if (reason == null || !reason.shouldDestroy() || EXPLODED.contains(projectile)) return;
                ServerPlayer owner = event.getServer().getPlayerList().getPlayer(hit.owner());
                if (owner != null && owner.getLevel() == hit.level()) detonate(hit, owner);
            });
        }
        EXPLODED.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        HITS.clear();
        EXPLODED.clear();
    }

    private static void detonate(Impact hit, ServerPlayer owner) {
        var values = DefsQueries.mechanicValues(owner.getServer(), owner.getUUID(), MECHANIC);
        if (values.isEmpty()) return;
        float damage = (float) (hit.damage() * value(values, "damage_fraction", 0.15));
        // 沿用存档中的 radius_per_damage 键，现在表示每 √直击伤害增加的格数。
        double radius = baseRadius(hit.damage(), value(values, "radius_base", 2.0),
                value(values, "radius_per_damage", 0.5));
        if (!Float.isFinite(damage) || damage <= 0 || !Double.isFinite(radius) || radius <= 0) return;

        SimulatedExplosion.execute(hit.level(), hit.center(), radius, damage,
                DamageSourcesCompat.explosion(null, owner),
                target -> !hit.directTargets().contains(target.getUUID())
                        && HostileTargetManager.shouldAttackPlayer(target, owner),
                true, owner, 0.0, "secondary_explosion");
    }

    public static double baseRadius(double directDamage, double base, double scale) {
        return base + scale * Math.sqrt(directDamage);
    }

    private static double value(DefsQueries.MechanicValues values, String key, double fallback) {
        return values.get(key, MechanicValueDefs.defaultValueOf(MECHANIC, key, fallback));
    }
}
