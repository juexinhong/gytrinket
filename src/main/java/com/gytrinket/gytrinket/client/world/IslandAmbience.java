package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.core.world.IslandTeleporter;
import com.gytrinket.gytrinket.core.world.TownTemplatePlacer;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.shaders.FogShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FogRenderer.FogMode;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 战场维度的氛围层：近距尘霾 + 飘灰 + 远处炮火闷响。
 * <p>
 * 全部只在客户端、只在孤岛维度里生效，离开维度立刻恢复原样。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class IslandAmbience {

    /** 远处炮火的倒计时（tick） */
    private static int boomCooldown = 400;
    /** 上一次爆点，避免声音总是从一个方向来 */
    private static Vec3 lastBoom = Vec3.ZERO;

    private IslandAmbience() {
    }

    /**
     * 轻尘：只把远处压淡一点，保留中景的可读性（不要糊成一片）。
     */
    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || event.getMode() != FogMode.FOG_TERRAIN || event.getType() != FogType.NONE) {
            return;
        }
        if (!level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            return;
        }
        float renderDistance = minecraft.options.getEffectiveRenderDistance() * 16.0F;
        // 城内高处延后起雾，进入下层街道时渐变为浓雾，城外沿用战场的能见度。
        Vec3 eye = event.getCamera().getPosition();
        double localY = eye.y - TownTemplatePlacer.LIFT;
        float city = Mth.clamp((float) ((285.0 - Math.hypot(eye.x, eye.z)) / 45.0), 0.0F, 1.0F);
        // 雾集中在云带，走到城下地面后重新看得见悬岩和远处的山脊。
        float valley = city * Mth.clamp((float) ((24.0 - localY) / 32.0), 0.0F, 1.0F)
                * Mth.clamp((float) ((localY + 40.0) / 32.0), 0.0F, 1.0F);
        float far = Math.max(64.0F, renderDistance - 12.0F + 10.0F * city);
        far = Mth.lerp(valley, far, Math.min(142.0F, far));
        // 柱形雾也按垂直高差裁切。站在北岸时塔尖比视线高 211 格，需给上方留出
        // 淡出区间。保留起雾位置、谷底浓雾与客户端区块加载范围。
        float tower = Mth.clamp((float) (258.0 - localY + 30.0) - far, 0.0F, 50.0F);
        float upperCity = city * Mth.clamp((float) ((localY - 22.0) / 12.0), 0.0F, 1.0F);
        // 短视距时西侧拱桥紧挨区块边界，让最近几跨在开始淡出前保留明暗层次。
        float nearBridges = upperCity * Mth.clamp((renderDistance - 128.0F) / 64.0F, 0.0F, 1.0F)
                * Mth.clamp((256.0F - renderDistance) / 64.0F, 0.0F, 1.0F);
        event.setNearPlaneDistance(far * (0.42F + 0.34F * city - 0.54F * valley + 0.145F * nearBridges));
        event.setFarPlaneDistance(far + tower * upperCity * Mth.clamp((renderDistance - 128.0F) / 64.0F, 0.0F, 1.0F));
        event.setFogShape(FogShape.CYLINDER);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) {
            return;
        }
        if (!level.dimension().equals(IslandTeleporter.ISLAND_DIMENSION)) {
            return;
        }
        RandomSource random = level.random;

        // 金枝下的稀疏光点替代城内黑灰，战场仍使用原来的飘灰。
        boolean inCity = player.getY() >= TownTemplatePlacer.LIFT
                && player.getX() * player.getX() + player.getZ() * player.getZ() < 265 * 265;
        if (inCity) {
            if (random.nextInt(15) == 0) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                double radius = 10.0 + random.nextDouble() * 9.0;
                level.addParticle(ParticleTypes.END_ROD, player.getX() + Math.cos(angle) * radius,
                        player.getY() + 1.0 + random.nextDouble() * 9.0,
                        player.getZ() + Math.sin(angle) * radius, 0.013, -0.026, 0.006);
            }
        } else {
            spawnAsh(level, player, random);
        }

        // 远处炮火：偶尔从地平线方向传来一声闷响
        if (--boomCooldown > 0) {
            return;
        }
        boomCooldown = 600 + random.nextInt(1400);
        double angle = random.nextDouble() * Math.PI * 2.0;
        double distance = 90.0 + random.nextDouble() * 120.0;
        double bx = player.getX() + Math.cos(angle) * distance;
        double bz = player.getZ() + Math.sin(angle) * distance;
        int by = level.getHeight(Heightmap.Types.WORLD_SURFACE, (int) bx, (int) bz);
        lastBoom = new Vec3(bx, by, bz);
        level.playLocalSound(bx, by + 4.0, bz, SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT,
                0.45F, 0.55F + random.nextFloat() * 0.2F, false);
    }

    private static void spawnAsh(ClientLevel level, LocalPlayer player, RandomSource random) {
        for (int i = 0; i < 3; i++) {
            if (random.nextInt(3) != 0) {
                continue;
            }
            double x = player.getX() + (random.nextDouble() - 0.5) * 26.0;
            double y = player.getY() + 2.0 + random.nextDouble() * 8.0;
            double z = player.getZ() + (random.nextDouble() - 0.5) * 26.0;
            level.addParticle(ParticleTypes.ASH, x, y, z,
                    (random.nextDouble() - 0.5) * 0.02,
                    -0.01 - random.nextDouble() * 0.02,
                    (random.nextDouble() - 0.5) * 0.02);
            if (random.nextInt(6) == 0) {
                level.addParticle(ParticleTypes.WHITE_ASH, x, y, z, 0.0, -0.015, 0.0);
            }
        }
    }
}
