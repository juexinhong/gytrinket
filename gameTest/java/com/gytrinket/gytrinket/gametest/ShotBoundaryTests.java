package com.gytrinket.gytrinket.gametest;

import com.gytrinket.gytrinket.core.projectile.ConstructShotBatch;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import com.gytrinket.gytrinket.core.entity.construct.wingman.ExplosiveProjectile;
import com.gytrinket.gytrinket.core.projectile.ConstructFlightBoundary;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(GyTrinketGameTests.MODID)
@PrefixGameTestTemplate(false)
public final class ShotBoundaryTests {
    /** 探测当前实体模拟区的西边界，不依赖配置里的视距，也不申请区块票。 */
    private static Vec3 westEdge(GameTestHelper test) {
        ServerLevel world = test.getLevel();
        BlockPos anchor = test.absolutePos(new BlockPos(2, 1, 2));
        int x = anchor.getX() & ~15;
        int z = (anchor.getZ() & ~15) + 8;
        int y = world.getMaxBuildHeight() - 8;
        if (!world.isPositionEntityTicking(new BlockPos(x, y, z))) {
            throw new IllegalStateException("Test chunk is not entity ticking at " + anchor);
        }
        for (int i = 0; i < 128; i++, x -= 16) {
            if (!world.isPositionEntityTicking(new BlockPos(x - 1, y, z))) {
                return new Vec3(x, y, z + 0.5);
            }
        }
        throw new IllegalStateException("Missing western simulation boundary");
    }

    private static void checkLimit(ServerLevel world, Vec3 start, Vec3 delta, double expected) {
        double actual = ConstructFlightBoundary.limit(world, start, delta);
        double error = Math.abs(actual - expected) * Math.max(1, delta.length());
        if (!Double.isFinite(actual) || actual < 0 || actual > 1 || error > 0.00001) {
            throw new IllegalStateException(start + " + " + delta + ": expected " + expected + ", got " + actual);
        }
    }

    @GameTest(template = "empty", batch = "shot_boundary")
    public static void flightStopsAtFirstInactiveChunk(GameTestHelper test) {
        test.runAfterDelay(4, () -> {
            var world = test.getLevel();
            Vec3 edge = westEdge(test);
            Vec3 start = edge.add(0.25, 0, 0);
            checkLimit(world, start, new Vec3(2, 0, 0), 1);
            checkLimit(world, start, new Vec3(-1, 0, 0), 0.25);
            checkLimit(world, start, new Vec3(-1, 0, 2), 0.25);
            checkLimit(world, edge, new Vec3(-1, 0, 0), 0);
            checkLimit(world, edge.add(-0.125, 0, 0), new Vec3(1, 0, 0), 0);

            // GameTest 的原点可随机落在负数百万格。终点必须在当前西边界以西，保持 Z 不变。
            Vec3 remote = new Vec3(Math.min(0, edge.x) - 8192.25, edge.y, edge.z);
            int farX = (int) Math.floor(remote.x) >> 4;
            int farZ = (int) Math.floor(remote.z) >> 4;
            if (world.getChunkSource().getChunkNow(farX, farZ) != null) {
                throw new IllegalStateException("Remote test chunk already loaded");
            }
            checkLimit(world, remote, new Vec3(2, 0, 2), 0);
            Vec3 longShot = remote.subtract(start);
            checkLimit(world, start, longShot, 0.25 / -longShot.x);
            if (world.getChunkSource().getChunkNow(farX, farZ) != null) {
                throw new IllegalStateException("Flight check loaded the remote chunk");
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "shot_boundary")
    public static void batchedShellDiscardsWithoutBlast(GameTestHelper test) {
        test.runAfterDelay(4, () -> {
            var world = test.getLevel();
            Vec3 edge = westEdge(test);
            var wingman = ModEntities.WINGMAN_CONSTRUCT.get().create(world);
            wingman.setPos(edge.add(2.25, 0, 0));
            // 保留发射实体引用，无主僚机和测试弹都不加入世界，避免命中相邻用例。
            var shell = new ExplosiveProjectile(world, wingman, 2) {
                boolean detonated;

                @Override
                public void finishFlight() {
                    detonated = true;
                    discard();
                }
            };
            shell.setPos(wingman.position());
            shell.setDeltaMovement(-2, 0, 0);
            shell.launch();
            test.runAfterDelay(4, () -> {
                // 第一段正常移动 2 格，第二段应在边界内销毁，不能先飞越再在下一刻移除。
                if (!shell.isRemoved() || shell.detonated || shell.getX() < edge.x || shell.getX() > edge.x + 0.00001) {
                    throw new IllegalStateException("Shell at " + shell.position() + ", edge " + edge
                            + ", removed=" + shell.isRemoved() + ", detonated=" + shell.detonated);
                }
                test.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "shot_boundary")
    public static void interceptorHitsBeforeBoundary(GameTestHelper test) {
        test.runAfterDelay(4, () -> {
            var world = test.getLevel();
            Vec3 edge = westEdge(test);
            var target = EntityType.CREEPER.create(world);
            target.setNoAi(true);
            target.setPos(edge.add(1, 0, 0));
            world.addFreshEntity(target);
            var hit = new Arrow(EntityType.ARROW, world);
            var miss = new Arrow(EntityType.ARROW, world);
            try {
                hit.setPos(edge.add(3, 1, 0));
                hit.setBaseDamage(2);
                hit.setDeltaMovement(-5, 0, 0);
                ConstructShotBatch.launchInterceptorArrow(world, hit);
                hit.tick();
                if (target.getHealth() != target.getMaxHealth() - 10) {
                    throw new IllegalStateException("Clipping lost a valid hit or changed its damage " + target.getHealth());
                }
                miss.setPos(edge.add(1, 1, 3));
                miss.setDeltaMovement(-5, 0, 0);
                ConstructShotBatch.launchInterceptorArrow(world, miss);
                miss.tick();
                if (!miss.isRemoved() || miss.getX() < edge.x) {
                    throw new IllegalStateException("Interceptor left the simulated area " + miss.position());
                }
            } finally {
                target.discard();
                hit.discard();
                miss.discard();
            }
            test.succeed();
        });
    }
}
