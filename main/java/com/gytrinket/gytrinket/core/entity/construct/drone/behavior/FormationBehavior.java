package com.gytrinket.gytrinket.core.entity.construct.drone.behavior;

import com.gytrinket.gytrinket.config.Config;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneArrayParams;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneBeamManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.DroneConstructEntity;
import com.gytrinket.gytrinket.core.entity.construct.ConstructGroupCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 列队阵列行为处理器
 * <p>
 * 无人机排列成V字形阵型跟随玩家，左右两侧分布，越往外越靠后。
 * 翼根无人机可以自由攻击，攻击后向下游传递。非翼根无人机收到传递后才能攻击。
 */
public class FormationBehavior implements IDroneBehavior {
    private static int getConfigAttackPassDelay() { return Config.FORMATION_ATTACK_PASS_DELAY.get(); }
    private static final double MIN_DOT = Math.cos(Math.toRadians(30.0D));

    private final float lineSpacing = 0.7F;
    private final float lineHeight = 1.0F;
    private final float wingRootDistance = 1.5F;
    private final double backwardOffsetFactor = 0.4D;

    private static final Map<UUID, AttackPassState> attackPassStates = new HashMap<>();
    private static final Set<UUID> tickedPlayers = new HashSet<>();

    private static class AttackPassState {
        public int leftTimer = 0;
        public int rightTimer = 0;
        public int leftCurrentIndex = -1;
        public int rightCurrentIndex = -1;
    }

    @Override
    public Set<String> getRequiredTags() {
        Set<String> tags = new HashSet<>();
        tags.add("array");
        tags.add("formation");
        return tags;
    }

    @Override
    public Vec3 updatePosition(Entity drone, LivingEntity owner, float orbitAngle, float deltaTime) {
        if (!(drone instanceof DroneConstructEntity droneEntity)) return Vec3.ZERO;
        if (owner == null || !owner.isAlive()) return Vec3.ZERO;

        Vec3 targetPos = calculateTargetPosition(owner, droneEntity);

        droneEntity.getNavigation().stop();
        droneEntity.setDeltaMovement(Vec3.ZERO);

        droneEntity.teleportTo(targetPos.x, targetPos.y, targetPos.z);

        return targetPos;
    }

    private Vec3 calculateTargetPosition(LivingEntity owner, DroneConstructEntity drone) {
        Vec3 ownerPos = owner.position();
        float ownerYaw = owner.getYRot();
        double ownerYawRad = Math.toRadians(ownerYaw);

        double frontX = Math.sin(ownerYawRad);
        double frontZ = -Math.cos(ownerYawRad);

        double rightX = -Math.cos(ownerYawRad);
        double rightZ = -Math.sin(ownerYawRad);

        boolean isLeftSide = drone.isLeftSide();
        int sideIndex = drone.getSideIndex();

        double sideOffsetX = isLeftSide ? -rightX : rightX;
        double sideOffsetZ = isLeftSide ? -rightZ : rightZ;

        double sideDistance = wingRootDistance + sideIndex * lineSpacing;
        double backwardOffset = sideIndex * backwardOffsetFactor;

        double x = ownerPos.x + sideOffsetX * sideDistance + frontX * backwardOffset;
        double y = ownerPos.y + lineHeight;
        double z = ownerPos.z + sideOffsetZ * sideDistance + frontZ * backwardOffset;

        return new Vec3(x, y, z);
    }

    @Override
    public LivingEntity nearestTarget(Entity drone, LivingEntity owner, float range) {
        if (!(drone instanceof DroneConstructEntity member) || owner == null) return null;
        Vec3 look = drone.getLookAngle().normalize();
        LivingEntity nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (LivingEntity target : ConstructGroupCache.getInstance().formationCandidates(owner, range)) {
            double distance = target.distanceToSqr(owner);
            if (distance < best && inView(member, owner, target, look)) {
                best = distance;
                nearest = target;
            }
        }
        return nearest;
    }

    @Override
    public List<LivingEntity> searchTargets(Entity drone, LivingEntity owner, float range) {
        if (!(drone instanceof DroneConstructEntity member) || owner == null) return List.of();
        Vec3 look = drone.getLookAngle().normalize();
        List<LivingEntity> valid = new ArrayList<>();
        for (LivingEntity target : ConstructGroupCache.getInstance().formationCandidates(owner, range)) {
            if (inView(member, owner, target, look)) valid.add(target);
        }
        valid.sort(Comparator.comparingDouble(target -> target.distanceToSqr(owner)));
        return valid;
    }

    // 光束允许越障，保留列队原有的目标过滤与视锥规则。
    private static boolean inView(DroneConstructEntity drone, LivingEntity owner, LivingEntity target, Vec3 look) {
        if (target == owner || target.isRemoved() || target.isDeadOrDying()) return false;
        if (target instanceof Player player && !player.isCreative()) return false;
        if (target instanceof DroneConstructEntity other && other.getOwnerUUID() != null
                && other.getOwnerUUID().equals(drone.getOwnerUUID())) return false;
        Vec3 toTarget = target.position().add(0, target.getBbHeight() / 2, 0).subtract(drone.position()).normalize();
        return look.dot(toTarget) >= MIN_DOT;
    }

    @Override
    public void executeAttack(Entity drone, LivingEntity owner, LivingEntity target, boolean canAttack) {
    }

    public static void onWingRootAttack(DroneConstructEntity drone, LivingEntity target) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) return;

        AttackPassState state = attackPassStates.computeIfAbsent(ownerUUID, k -> new AttackPassState());

        if (drone.isLeftSide()) {
            state.leftCurrentIndex = 1;
            state.leftTimer = getConfigAttackPassDelay();
        } else {
            state.rightCurrentIndex = 1;
            state.rightTimer = getConfigAttackPassDelay();
        }
    }

    public static void onNonWingRootAttack(DroneConstructEntity drone) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) return;

        AttackPassState state = attackPassStates.get(ownerUUID);
        if (state == null) return;

        if (drone.isLeftSide()) {
            if (state.leftCurrentIndex >= 0) {
                state.leftCurrentIndex++;
                state.leftTimer = getConfigAttackPassDelay();
            }
        } else {
            if (state.rightCurrentIndex >= 0) {
                state.rightCurrentIndex++;
                state.rightTimer = getConfigAttackPassDelay();
            }
        }
    }

    public static void terminateAttackPass(DroneConstructEntity drone) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) return;

        AttackPassState state = attackPassStates.get(ownerUUID);
        if (state == null) return;

        if (drone.isLeftSide()) {
            state.leftCurrentIndex = -1;
            state.leftTimer = 0;
        } else {
            state.rightCurrentIndex = -1;
            state.rightTimer = 0;
        }
    }

    public static boolean canNonWingRootAttack(DroneConstructEntity drone) {
        UUID ownerUUID = drone.getOwnerUUID();
        if (ownerUUID == null) return false;

        AttackPassState state = attackPassStates.get(ownerUUID);
        if (state == null) return false;

        int wingIndex = drone.getWingIndex();

        if (drone.isLeftSide()) {
            return state.leftTimer == 0 && state.leftCurrentIndex == wingIndex;
        } else {
            return state.rightTimer == 0 && state.rightCurrentIndex == wingIndex;
        }
    }

    public static void triggerNextAttack(UUID ownerUUID, boolean isLeftSide) {
        AttackPassState state = attackPassStates.get(ownerUUID);
        if (state == null) return;

        if (isLeftSide) {
            state.leftTimer = getConfigAttackPassDelay();
        } else {
            state.rightTimer = getConfigAttackPassDelay();
        }
    }

    public static void tickAttackPass(UUID ownerUUID) {
        if (tickedPlayers.contains(ownerUUID)) {
            return;
        }
        tickedPlayers.add(ownerUUID);

        AttackPassState state = attackPassStates.get(ownerUUID);
        if (state == null) return;

        if (state.leftTimer > 0) {
            state.leftTimer--;
        }

        if (state.rightTimer > 0) {
            state.rightTimer--;
        }
    }

    public static void resetTickState() {
        tickedPlayers.clear();
    }

    public static void performBeamAttack(DroneConstructEntity drone, LivingEntity target) {
        Vec3 pos = drone.position().add(0, drone.getBbHeight() * 0.5, 0);
        Level level = drone.getLevel();

        if (level instanceof ServerLevel serverLevel) {
            UUID ownerUUID = drone.getOwnerUUID();
            Vec3 direction;

            if (target != null) {
                Vec3 targetCenterPos = target.position().add(0, target.getBbHeight() * 0.5, 0);
                direction = targetCenterPos.subtract(pos).normalize();
            } else {
                direction = drone.getLookAngle();
            }

            float droneDamage = (float) drone.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            // 阵列伤害倍率（独立乘区）：光束伤害 = 攻击力属性 × 列队阵列伤害倍率（默认 2.0）
            double damageMult = DroneArrayParams.getDamageMultiplier(
                    drone.getServer(), drone.getOwnerUUID(), DroneArrayParams.SET_FORMATION);
            float beamDamage = droneDamage * (float) damageMult;

            DroneBeamManager.fireBeam(serverLevel, drone, pos, direction, beamDamage, ownerUUID);
            drone.triggerAttackAnimation();
        }
    }

    @Override
    public float getAttackInterval() {
        return (float) com.gytrinket.gytrinket.core.defs.MechanicValueDefs.defaultValueOf(
                "drone_module_items", "attack_interval", 0.5);
    }

    @Override
    public boolean isCombatMode() {
        return true;
    }
}
