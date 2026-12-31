package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleData;
import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleRenderManager;
import com.gytrinket.gytrinket.client.effect.particle.ShieldParticleTickEvent;
import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * 开发用护盾粒子观察台。
 * <p>
 * 在指定位置刷一个带 {@code gy_shield_demo} 标签的隐形盔甲架作为粒子锚点，
 * 然后按玩家的真实受击逻辑（中心 + 三圈六边形，共 19 颗）在锚点周围生成宝石粒子，
 * 并用摄像机观察。配合 {@link ShieldParticleTickEvent#freezeAging} 可以冻结年龄，
 * 在任意角度反复截图对比着色器效果。
 */
public final class ShieldDemoHarness {

    private static final String TAG = "gy_shield_demo";

    private static boolean auto = false;
    private static int tickCounter = 0;
    /** 自动循环：每 20 刻（=粒子寿命）替换一批，绝不会越堆越多 */
    private static int burstInterval = 20;
    private static double targetX, targetY, targetZ;
    /** 观察台自己的批次号：破裂谱系要求批次号递增才会触发让位/作废 */
    private static int demoBurstId = 1000;

    private ShieldDemoHarness() {
    }

    // ===================== 控制 =====================

    /** 在指定位置搭观察台并把摄像机摆到斜前方 */
    public static void start(Minecraft mc, double x, double y, double z, double distance, double azimuthDeg) {
        targetX = x;
        targetY = y;
        targetZ = z;

        var server = mc.getSingleplayerServer();
        if (server != null) {
            CommandSourceStack source = serverSource(mc);
            if (source != null) {
                server.execute(() -> {
                    server.getCommands().performPrefixedCommand(source, "kill @e[tag=" + TAG + "]");
                    server.getCommands().performPrefixedCommand(source, String.format(Locale.ROOT,
                            "summon minecraft:armor_stand %.3f %.3f %.3f {Tags:[\"%s\"],Invisible:1b,Marker:1b,NoGravity:1b,Invulnerable:1b,Silent:1b,CustomName:'{\"text\":\"%s\"}'}",
                            x, y, z, TAG, TAG));
                });
            }
        }

        double azimuth = Math.toRadians(azimuthDeg);
        double camX = x + Math.sin(azimuth) * distance;
        double camZ = z + Math.cos(azimuth) * distance;
        double camY = y + 1.15;
        placeCamera(mc, camX, camY, camZ, x, y + 0.85, z);

        ShieldParticleRenderManager.getInstance().clear();
        auto = !ShieldParticleTickEvent.freezeAging;
        tickCounter = 0;
        gytrinket.LOGGER.info("[shielddemo] target {} {} {} cam {} {} {}", x, y, z, camX, camY, camZ);
    }

    public static void stop(Minecraft mc) {
        auto = false;
        ShieldParticleRenderManager.getInstance().clear();
        ShieldParticleTickEvent.freezeAging = false;
        var server = mc.getSingleplayerServer();
        CommandSourceStack source = serverSource(mc);
        if (server != null && source != null) {
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    source, "kill @e[tag=" + TAG + "]"));
        }
    }

    /**
     * 服务端命令源：直接以本机玩家身份执行，这样 {@code @s} 之类的选择器才认得人，
     * 权限也跟玩家一致（单机开作弊时就是 OP）。
     */
    public static CommandSourceStack serverSource(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            return null;
        }
        ServerPlayer serverPlayer = server.getPlayerList().getPlayer(mc.player.getUUID());
        if (serverPlayer == null) {
            return null;
        }
        return serverPlayer.createCommandSourceStack();
    }

    public static void setFreeze(boolean value) {
        ShieldParticleTickEvent.freezeAging = value;
        if (value) {
            // 冻结时停止自动生成，避免粒子永不过期而无限堆积
            auto = false;
        }
    }

    public static void setAuto(boolean value) {
        auto = value && !ShieldParticleTickEvent.freezeAging;
        tickCounter = 0;
    }

    /** 绕观察台旋转镜头（度, 距离, 眼睛高度） */
    public static void orbit(Minecraft mc, double azimuthDeg, double distance, double eyeHeight) {
        double azimuth = Math.toRadians(azimuthDeg);
        double camX = targetX + Math.sin(azimuth) * distance;
        double camZ = targetZ + Math.cos(azimuth) * distance;
        double camY = targetY + eyeHeight;
        placeCamera(mc, camX, camY, camZ, targetX, targetY + 0.85, targetZ);
    }

    /** 把当前所有粒子的年龄固定到指定刻数 */
    public static void setAge(int age) {
        for (ShieldParticleData particle : ShieldParticleRenderManager.getInstance().getParticles()) {
            particle.age = Math.max(0, Math.min(particle.lifetime - 1, age));
        }
    }

    public static void burst(Minecraft mc) {
        Entity target = findTarget(mc);
        if (target == null) {
            gytrinket.LOGGER.warn("[shielddemo] target entity not loaded yet");
            return;
        }
        // 单次观察：先清空，保证永远只有一批 19 颗
        ShieldParticleRenderManager.getInstance().clear();
        spawnBurst(mc, target);
    }

    /**
     * 破裂观察：在观察台上放一次护盾破裂（整层壳炸开）。
     * <p>
     * 冲击方向取"球心 → 摄像机"，这样冲击点那圈密碎片正对镜头，方便和受击粒子对比。
     */
    public static void breakBurst(Minecraft mc) {
        Entity target = findTarget(mc);
        if (target == null) {
            gytrinket.LOGGER.warn("[shielddemo] target entity not loaded yet");
            return;
        }
        ShieldParticleRenderManager.getInstance().clear();

        double centerX = target.getX();
        double centerY = target.getY() + 0.95;
        double centerZ = target.getZ();

        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        ShieldParticleRenderManager.getInstance().spawnBreakBurst(target.getId(),
                centerX, centerY, centerZ,
                eye.x - centerX, eye.y - centerY, eye.z - centerZ,
                ++demoBurstId, 20261104L);
        gytrinket.LOGGER.info("[shielddemo] break burst at {} {} {} | target#{} @ {} {} {} | player {} {} {}",
                centerX, centerY, centerZ, target.getId(), target.getX(), target.getY(), target.getZ(),
                mc.player == null ? "-" : mc.player.getX(),
                mc.player == null ? "-" : mc.player.getY(),
                mc.player == null ? "-" : mc.player.getZ());
    }

    public static void tick(Minecraft mc) {
        if (!auto || ShieldParticleTickEvent.freezeAging || mc.level == null || mc.player == null) {
            return;
        }
        if (++tickCounter % burstInterval != 0) {
            return;
        }
        burst(mc);
    }

    // ===================== 粒子生成 =====================

    private static Entity findTarget(Minecraft mc) {
        if (mc.level == null) {
            return null;
        }
        // 客户端拿不到服务端的 Tags（不同步），所以按“离锚点最近的盔甲架”认领
        Entity nearest = null;
        double best = 16.0D;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand)) {
                continue;
            }
            double dx = entity.getX() - targetX;
            double dy = entity.getY() - targetY;
            double dz = entity.getZ() - targetZ;
            double dist = dx * dx + dy * dy + dz * dz;
            if (dist < best) {
                best = dist;
                nearest = entity;
            }
        }
        return nearest;
    }

    /** Preview the gameplay layout with all points visible on the same frame. */
    private static void spawnBurst(Minecraft mc, Entity target) {
        Vec3 origin = target.position().add(0, 0.95, 0);
        Vec3 direction = mc.gameRenderer.getMainCamera().getPosition().subtract(origin);
        if (direction.lengthSqr() < 1e-8) direction = new Vec3(0, 0, 1);
        Vec3 ringAxis = direction;
        com.gytrinket.gytrinket.core.shield.ShieldRingLayout.visit(ringAxis, false, false, (point, delay) ->
                ShieldParticleRenderManager.getInstance().addParticle(target.getId(), 0, 0.95, 0,
                        point.x, point.y, point.z, point.x, point.y, point.z, 0, 0, ringAxis));
    }

    // ===================== 摄像机 =====================

    public static void placeCamera(Minecraft mc, double x, double y, double z,
                                   double lookX, double lookY, double lookZ) {
        if (mc.player == null) {
            return;
        }
        // 传入的是“眼睛位置”，玩家坐标是脚底，要减去视高
        double feetY = y - mc.player.getEyeHeight();
        double dx = lookX - x;
        double dy = lookY - y;
        double dz = lookZ - z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(1.0E-4D, horizontal)));

        mc.options.pauseOnLostFocus = false;
        if (mc.screen != null) {
            mc.setScreen(null);
        }
        mc.player.getAbilities().mayfly = true;
        mc.player.getAbilities().flying = true;
        mc.player.getAbilities().instabuild = true;
        mc.player.getAbilities().invulnerable = true;
        mc.player.onUpdateAbilities();
        mc.player.setDeltaMovement(0, 0, 0);
        mc.player.setPos(x, feetY, z);
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.setOldPosAndRot();

        // 客户端摆完还要让服务端也认这个位置，否则下一包位置校正会把镜头拉回去
        var server = mc.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
                if (sp == null) {
                    return;
                }
                sp.setDeltaMovement(0, 0, 0);
                sp.setPos(x, feetY, z);
                sp.setYRot(yaw);
                sp.setXRot(pitch);
                sp.setOldPosAndRot();
                sp.connection.teleport(x, feetY, z, yaw, pitch);
            });
        }
    }
}
