package com.gytrinket.gytrinket.core.world;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.core.world.terrain.GlaucusLairLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * 蓝龙巢穴（科幻大面积圆形战场）程序化结构片段。
 * <p>
 * 逐区块按列实时计算方块（无需整座结构常驻内存），包含：
 * <ul>
 *   <li>半径 100 格的深板岩装甲战斗甲板（8×8 模组化网格、4 道同心嵌入式青蓝能量环、8 条径向导能通道）；</li>
 *   <li>中央八边形抬升召唤祭坛与 {@code gytrinket:glaucus_summon_beacon} 触发方块；</li>
 *   <li>中环 8 座低矮科幻战术偏转阵列（不阻挡蓝龙飞行路线）；</li>
 *   <li>外缘 8 座内倾高耸科幻约束塔（带竖向青蓝能量芯与远距可见塔顶灯塔）及 4 座正交入口坡道；</li>
 *   <li>甲板下方金属托底与直达地表的支撑柱、上方 52 格净空。</li>
 * </ul>
 */
public class GlaucusLairPiece extends StructurePiece {

    private static final int RADIUS = GlaucusLairLayout.ARENA_RADIUS;
    private static final int OUTER_EXTENT = GlaucusLairLayout.OUTER_EXTENT;
    private static final int CLEAR_HEIGHT = 52;
    private static final int SUPPORT_DEPTH = 48;

    private static final double[] ENERGY_RINGS = {24.0D, 50.0D, 76.0D, 95.0D};
    private static final int PYLON_COUNT = 8;
    private static final double PYLON_RING_RADIUS = 93.0D;
    private static final double NODE_RING_RADIUS = 62.0D;
    private static final double SQRT2_INV = 1.0D / Math.sqrt(2.0D);

    private static final double[] PYLON_COS = new double[PYLON_COUNT];
    private static final double[] PYLON_SIN = new double[PYLON_COUNT];

    static {
        for (int k = 0; k < PYLON_COUNT; k++) {
            double angle = Math.toRadians(22.5D + k * 45.0D);
            PYLON_COS[k] = Math.cos(angle);
            PYLON_SIN[k] = Math.sin(angle);
        }
    }

    private final int centerX;
    private final int deckY;
    private final int centerZ;

    public GlaucusLairPiece(int centerX, int deckY, int centerZ) {
        super(ModWorldgen.GLAUCUS_LAIR_PIECE.get(), 0, makeBox(centerX, deckY, centerZ));
        this.centerX = centerX;
        this.deckY = deckY;
        this.centerZ = centerZ;
    }

    public GlaucusLairPiece(CompoundTag tag) {
        super(ModWorldgen.GLAUCUS_LAIR_PIECE.get(), tag);
        this.centerX = tag.getInt("CX");
        this.deckY = tag.getInt("CY");
        this.centerZ = tag.getInt("CZ");
    }

    private static BoundingBox makeBox(int cx, int cy, int cz) {
        return new BoundingBox(
                cx - OUTER_EXTENT, cy - SUPPORT_DEPTH, cz - OUTER_EXTENT,
                cx + OUTER_EXTENT, cy + CLEAR_HEIGHT, cz + OUTER_EXTENT
        );
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("CX", this.centerX);
        tag.putInt("CY", this.deckY);
        tag.putInt("CZ", this.centerZ);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator,
                            RandomSource random, BoundingBox box, ChunkPos chunkPos, BlockPos pos) {
        int minX = Math.max(box.minX(), this.centerX - OUTER_EXTENT);
        int maxX = Math.min(box.maxX(), this.centerX + OUTER_EXTENT);
        int minZ = Math.max(box.minZ(), this.centerZ - OUTER_EXTENT);
        int maxZ = Math.min(box.maxZ(), this.centerZ + OUTER_EXTENT);
        if (minX > maxX || minZ > maxZ) {
            return;
        }

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState deckTile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState deckPlate = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState deckBrick = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState darkTrim = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState quartz = Blocks.SMOOTH_QUARTZ.defaultBlockState();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState lodestone = Blocks.LODESTONE.defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState cyanGlass = Blocks.CYAN_STAINED_GLASS.defaultBlockState();
        BlockState blueGlass = Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
        BlockState endRod = Blocks.END_ROD.defaultBlockState();
        BlockState beacon = ModBlocks.GLAUCUS_SUMMON_BEACON.get().defaultBlockState();

        int minBuildY = level.getMinBuildHeight() + 1;
        int maxBuildY = level.getMaxBuildHeight() - 2;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        for (int wx = minX; wx <= maxX; wx++) {
            int dx = wx - this.centerX;
            int adx = Math.abs(dx);
            for (int wz = minZ; wz <= maxZ; wz++) {
                int dz = wz - this.centerZ;
                int adz = Math.abs(dz);
                double r = Math.hypot(dx, dz);

                boolean onCardinalRamp = isOnCardinalRamp(adx, adz, r);
                if (r > RADIUS + 3.5D && !onCardinalRamp) {
                    continue;
                }

                // 1. 清理战斗空域，避免周围孤岛断崖或弹坑切入甲板上方
                int clearTop = Math.min(maxBuildY, this.deckY + CLEAR_HEIGHT);
                if (r <= RADIUS + 3.5D || onCardinalRamp) {
                    for (int y = this.deckY + 1; y <= clearTop; y++) {
                        m.set(wx, y, wz);
                        if (!level.getBlockState(m).isAir()) {
                            level.setBlock(m, air, 2);
                        }
                    }
                }

                // 2. 四向正交入口坡道（r = 100..108）
                if (onCardinalRamp) {
                    placeCardinalRampColumn(level, m, wx, wz, adx, adz, minBuildY, deckPlate, deckBrick, quartz, lantern, cyanGlass, air);
                    continue;
                }

                if (r > RADIUS + 0.5D) {
                    continue;
                }

                // 3. 战斗甲板基础厚度与下缘斜面收口
                int hullDepth = r <= 90.0D ? 2 : (r <= 96.0D ? 1 : 0);
                for (int dy = 1; dy <= hullDepth; dy++) {
                    int wy = this.deckY - dy;
                    if (wy > minBuildY) {
                        placeSolid(level, m, wx, wy, wz, dy == 1 ? deckPlate : deckBrick);
                    }
                }

                // 4. 甲板表层（y = deckY）：8x8 模组化深色装甲板 + 同心青蓝能量环 + 8 条径向导能通道
                int cardinalDist = Math.min(adx, adz);
                double diagDist = Math.abs(adx - adz) * SQRT2_INV;
                double axisDist8 = Math.min(cardinalDist, diagDist);

                boolean energyCore = false;
                boolean energyBlue = false;
                boolean quartzTrim = false;
                boolean ironAccent = false;

                for (int i = 0; i < ENERGY_RINGS.length; i++) {
                    double ringDiff = Math.abs(r - ENERGY_RINGS[i]);
                    if (ringDiff <= 0.72D) {
                        energyCore = true;
                        energyBlue = (i & 1) == 1;
                    } else if (ringDiff <= 1.65D) {
                        quartzTrim = true;
                    }
                }

                if (r >= 11.5D && r <= 94.5D) {
                    if (axisDist8 <= 0.65D) {
                        if (energyCore) {
                            ironAccent = true;
                        } else {
                            energyCore = true;
                            energyBlue = true;
                        }
                    } else if (axisDist8 <= 1.65D) {
                        quartzTrim = true;
                    }
                }

                if (energyCore) {
                    if (this.deckY - 1 > minBuildY) {
                        placeSolid(level, m, wx, this.deckY - 1, wz, lantern);
                    }
                    placeSolid(level, m, wx, this.deckY, wz, energyBlue ? blueGlass : cyanGlass);
                } else if (ironAccent) {
                    placeSolid(level, m, wx, this.deckY, wz, iron);
                } else if (quartzTrim) {
                    placeSolid(level, m, wx, this.deckY, wz, quartz);
                } else {
                    int gx = Math.floorMod(dx, 8);
                    int gz = Math.floorMod(dz, 8);
                    BlockState floor = (gx == 0 || gz == 0) ? darkTrim
                            : ((gx == 1 || gz == 1 || gx == 7 || gz == 7) ? deckPlate : deckTile);
                    placeSolid(level, m, wx, this.deckY, wz, floor);
                }

                // 5. 甲板下方支撑柱（中央反应堆核心柱、中环 8 柱、外缘 8 塔基柱）
                if (isSupportColumn(dx, dz, r)) {
                    placeSupportColumn(level, m, wx, wz, this.deckY - hullDepth - 1, minBuildY, deckBrick, darkTrim, lantern, r <= 9.0D);
                }

                // 6. 中央八边形召唤祭坛与触发信标（r <= 12）
                if (r <= 12.2D) {
                    placeCentralDaisColumn(level, m, wx, wz, dx, dz, adx, adz, r, axisDist8,
                            deckPlate, darkTrim, chiseled, quartz, iron, lodestone, lantern, cyanGlass, endRod, beacon);
                }

                // 7. 中环 8 座低矮科幻偏转阵列（r ≈ 62）
                if (r >= NODE_RING_RADIUS - 4.0D && r <= NODE_RING_RADIUS + 4.0D) {
                    placeMidRingNodes(level, m, wx, wz, dx, dz, deckPlate, darkTrim, quartz, lantern, cyanGlass);
                }

                // 8. 外缘环形围边（r = 97.5..100.5，在四向入口处留出 11 格宽大门）
                if (r >= 97.4D && r <= RADIUS + 0.5D) {
                    placeOuterRimColumn(level, m, wx, wz, adx, adz, r, darkTrim, quartz, lantern, cyanGlass);
                }

                // 9. 外缘 8 座内倾高耸科幻约束塔（r ≈ 84..99）
                if (r >= 82.0D && r <= 100.0D) {
                    placePerimeterPylons(level, m, wx, wz, dx, dz, maxBuildY,
                            deckPlate, darkTrim, quartz, iron, lantern, cyanGlass, endRod);
                }
            }
        }
    }

    private static boolean isOnCardinalRamp(int adx, int adz, double r) {
        if (r < RADIUS - 0.5D || r > OUTER_EXTENT + 0.5D) {
            return false;
        }
        int major = Math.max(adx, adz);
        int minor = Math.min(adx, adz);
        return major >= RADIUS && major <= OUTER_EXTENT && minor <= 6;
    }

    private void placeCardinalRampColumn(WorldGenLevel level, BlockPos.MutableBlockPos m, int wx, int wz,
                                         int adx, int adz, int minBuildY,
                                         BlockState deckPlate, BlockState deckBrick, BlockState quartz,
                                         BlockState lantern, BlockState cyanGlass, BlockState air) {
        int major = Math.max(adx, adz);
        int minor = Math.min(adx, adz);
        int drop = Math.max(0, major - RADIUS);
        int surfaceY = this.deckY - drop;
        if (surfaceY <= minBuildY) {
            return;
        }

        // 清空坡道上方空间
        for (int y = surfaceY + 1; y <= this.deckY; y++) {
            m.set(wx, y, wz);
            if (!level.getBlockState(m).isAir()) {
                level.setBlock(m, air, 2);
            }
        }

        if (minor == 6) {
            // 两侧护栏镶边
            placeSolid(level, m, wx, surfaceY, wz, quartz);
            placeSolid(level, m, wx, surfaceY + 1, wz, (major & 3) == 0 ? lantern : quartz);
        } else if (minor == 0) {
            placeSolid(level, m, wx, surfaceY - 1, wz, lantern);
            placeSolid(level, m, wx, surfaceY, wz, cyanGlass);
        } else {
            placeSolid(level, m, wx, surfaceY, wz, deckPlate);
        }

        // 坡道下方落地支撑
        int stopY = Math.max(minBuildY, surfaceY - 24);
        int solidRun = 0;
        for (int y = surfaceY - 1; y >= stopY; y--) {
            m.set(wx, y, wz);
            BlockState existing = level.getBlockState(m);
            if (existing.is(Blocks.BEDROCK)) {
                break;
            }
            if (!existing.isAir() && existing.isSolidRender(level, m)) {
                solidRun++;
                if (solidRun >= 2) {
                    break;
                }
            } else {
                solidRun = 0;
                level.setBlock(m, deckBrick, 2);
            }
        }
    }

    private void placeCentralDaisColumn(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                        int wx, int wz, int dx, int dz, int adx, int adz,
                                        double r, double axisDist8,
                                        BlockState deckPlate, BlockState darkTrim, BlockState chiseled,
                                        BlockState quartz, BlockState iron, BlockState lodestone,
                                        BlockState lantern, BlockState cyanGlass, BlockState endRod, BlockState beacon) {
        // 第一层抬升平台（r <= 11.4 -> deckY + 1）
        if (r <= 11.4D) {
            boolean outerRing = r >= 10.1D;
            boolean spoke = axisDist8 <= 0.65D && r >= 6.2D;
            if (spoke) {
                placeSolid(level, m, wx, this.deckY, wz, lantern);
                placeSolid(level, m, wx, this.deckY + 1, wz, cyanGlass);
            } else {
                placeSolid(level, m, wx, this.deckY + 1, wz, outerRing ? quartz : deckPlate);
            }
        }

        // 第二层核心祭坛（r <= 6.2 -> deckY + 2）
        if (r <= 6.2D) {
            BlockState topState;
            if (adx == 0 && adz == 0) {
                topState = lodestone;
            } else if (adx <= 1 && adz <= 1) {
                placeSolid(level, m, wx, this.deckY + 1, wz, lantern);
                topState = cyanGlass;
            } else if (r >= 5.1D) {
                topState = quartz;
            } else if (r >= 3.8D) {
                topState = iron;
            } else {
                topState = ((dx + dz) & 1) == 0 ? darkTrim : chiseled;
            }
            placeSolid(level, m, wx, this.deckY + 2, wz, topState);
        }

        // 中央蓝龙召唤信标方块
        if (dx == 0 && dz == 0) {
            placeSolid(level, m, wx, this.deckY + 3, wz, beacon);
        }

        // 4 根低矮全息发射柱（位于 ±5, ±5，高度仅 +4 格，不阻挡战斗视线）
        if (adx == 5 && adz == 5) {
            placeSolid(level, m, wx, this.deckY + 2, wz, darkTrim);
            placeSolid(level, m, wx, this.deckY + 3, wz, lantern);
            placeSolid(level, m, wx, this.deckY + 4, wz, endRod);
        }
    }

    private void placeMidRingNodes(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                   int wx, int wz, int dx, int dz,
                                   BlockState deckPlate, BlockState darkTrim, BlockState quartz,
                                   BlockState lantern, BlockState cyanGlass) {
        for (int k = 0; k < PYLON_COUNT; k++) {
            double cx = PYLON_COS[k] * NODE_RING_RADIUS;
            double cz = PYLON_SIN[k] * NODE_RING_RADIUS;
            double ox = dx - cx;
            double oz = dz - cz;
            if (ox * ox + oz * oz > 25.0D) {
                continue;
            }
            // 投影到局部径向与切向坐标
            double radial = ox * PYLON_COS[k] + oz * PYLON_SIN[k];
            double tangent = -ox * PYLON_SIN[k] + oz * PYLON_COS[k];
            double aRad = Math.abs(radial);
            double aTan = Math.abs(tangent);
            if (aRad <= 1.25D && aTan <= 3.6D) {
                placeSolid(level, m, wx, this.deckY + 1, wz, aTan > 2.6D ? darkTrim : deckPlate);
                if (aTan <= 2.4D) {
                    placeSolid(level, m, wx, this.deckY + 2, wz, aRad <= 0.65D ? cyanGlass : lantern);
                    placeSolid(level, m, wx, this.deckY + 3, wz, quartz);
                } else {
                    placeSolid(level, m, wx, this.deckY + 2, wz, quartz);
                }
                return;
            }
        }
    }

    private void placeOuterRimColumn(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                     int wx, int wz, int adx, int adz, double r,
                                     BlockState darkTrim, BlockState quartz,
                                     BlockState lantern, BlockState cyanGlass) {
        int minor = Math.min(adx, adz);
        // 四向入口处（±5 格）保持畅通，并在两侧立低矮引导门柱
        if (minor <= 5) {
            if (minor == 5 && r >= 97.8D && r <= 99.6D) {
                placeSolid(level, m, wx, this.deckY + 1, wz, darkTrim);
                placeSolid(level, m, wx, this.deckY + 2, wz, quartz);
                placeSolid(level, m, wx, this.deckY + 3, wz, lantern);
                placeSolid(level, m, wx, this.deckY + 4, wz, cyanGlass);
            }
            return;
        }
        if (r >= 98.4D) {
            boolean beaconTick = ((adx + adz) % 10) == 0;
            placeSolid(level, m, wx, this.deckY + 1, wz, darkTrim);
            placeSolid(level, m, wx, this.deckY + 2, wz, beaconTick ? lantern : quartz);
        } else {
            placeSolid(level, m, wx, this.deckY + 1, wz, darkTrim);
        }
    }

    private void placePerimeterPylons(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                      int wx, int wz, int dx, int dz, int maxBuildY,
                                      BlockState deckPlate, BlockState darkTrim, BlockState quartz,
                                      BlockState iron, BlockState lantern, BlockState cyanGlass, BlockState endRod) {
        for (int k = 0; k < PYLON_COUNT; k++) {
            double bx = PYLON_COS[k] * PYLON_RING_RADIUS;
            double bz = PYLON_SIN[k] * PYLON_RING_RADIUS;
            double ox = dx - bx;
            double oz = dz - bz;
            if (ox * ox + oz * oz > 121.0D) {
                continue;
            }

            // radial > 0 表示朝外，< 0 表示朝战场中心内倾
            double radial = ox * PYLON_COS[k] + oz * PYLON_SIN[k];
            double tangent = -ox * PYLON_SIN[k] + oz * PYLON_COS[k];
            double aTan = Math.abs(tangent);
            if (aTan > 3.6D) {
                continue;
            }

            for (int h = 1; h <= 27; h++) {
                int wy = this.deckY + h;
                if (wy >= maxBuildY) {
                    break;
                }
                // 塔身随高度平滑向内倾斜，塑造未来科幻约束环轮廓
                double leanCenter = -Math.min(h, 24) * 0.28D;
                double localRad = radial - leanCenter;
                double aRad = Math.abs(localRad);

                if (h <= 4) {
                    // 底座宽基
                    if (aRad <= 3.1D && aTan <= 3.1D) {
                        BlockState state = (localRad < -1.8D && aTan <= 0.8D) ? lantern
                                : ((aRad > 2.2D || aTan > 2.2D) ? darkTrim : deckPlate);
                        placeSolid(level, m, wx, wy, wz, state);
                    }
                } else if (h <= 19) {
                    // 主塔身：深色装甲 + 白色石英外肋 + 面向战场中心的竖向青蓝能量芯
                    double halfW = h <= 11 ? 2.1D : 1.7D;
                    if (aRad <= halfW && aTan <= halfW) {
                        BlockState state;
                        if (localRad < -halfW + 0.95D && aTan <= 0.75D) {
                            state = cyanGlass;
                        } else if (localRad < -halfW + 1.85D && aTan <= 0.75D) {
                            state = lantern;
                        } else if (aTan >= halfW - 0.85D && localRad >= 0.0D) {
                            state = quartz;
                        } else {
                            state = (h % 4 == 0) ? darkTrim : deckPlate;
                        }
                        placeSolid(level, m, wx, wy, wz, state);
                    }
                } else if (h <= 24) {
                    // 塔顶发光约束冠（远距地标）
                    double crownW = (h == 22) ? 2.4D : 1.7D;
                    if (aRad <= crownW && aTan <= crownW) {
                        BlockState state;
                        if (h == 21 || h == 22 || h == 23) {
                            state = (aRad <= 1.0D && aTan <= 1.0D) ? lantern
                                    : ((h == 22 && (aRad > 1.5D || aTan > 1.5D)) ? cyanGlass : iron);
                        } else {
                            state = quartz;
                        }
                        placeSolid(level, m, wx, wy, wz, state);
                    }
                } else {
                    // 塔顶尖塔天线
                    if (aRad <= 0.65D && aTan <= 0.65D) {
                        placeSolid(level, m, wx, wy, wz, endRod);
                    }
                }
            }
            return;
        }
    }

    private static boolean isSupportColumn(int dx, int dz, double r) {
        if (r <= 9.0D) {
            return r >= 6.5D || (Math.abs(dx) <= 2 && Math.abs(dz) <= 2);
        }
        for (int k = 0; k < PYLON_COUNT; k++) {
            double px = PYLON_COS[k] * PYLON_RING_RADIUS;
            double pz = PYLON_SIN[k] * PYLON_RING_RADIUS;
            if ((dx - px) * (dx - px) + (dz - pz) * (dz - pz) <= 18.0D) {
                return true;
            }
            double mx = PYLON_COS[k] * 50.0D;
            double mz = PYLON_SIN[k] * 50.0D;
            if ((dx - mx) * (dx - mx) + (dz - mz) * (dz - mz) <= 6.5D) {
                return true;
            }
        }
        return false;
    }

    private static void placeSupportColumn(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                           int wx, int wz, int startY, int minBuildY,
                                           BlockState deckBrick, BlockState darkTrim, BlockState lantern,
                                           boolean coreShaft) {
        int endY = Math.max(minBuildY, startY - SUPPORT_DEPTH);
        int solidRun = 0;
        for (int y = startY; y >= endY; y--) {
            m.set(wx, y, wz);
            BlockState existing = level.getBlockState(m);
            if (existing.is(Blocks.BEDROCK)) {
                break;
            }
            if (!existing.isAir() && existing.isSolidRender(level, m)) {
                solidRun++;
                if (solidRun >= 3) {
                    break;
                }
            } else {
                solidRun = 0;
            }
            BlockState state = (coreShaft && Math.floorMod(y, 6) == 0) ? lantern
                    : ((Math.floorMod(y, 4) == 0) ? darkTrim : deckBrick);
            level.setBlock(m, state, 2);
        }
    }

    private static void placeSolid(WorldGenLevel level, BlockPos.MutableBlockPos m,
                                   int x, int y, int z, BlockState state) {
        m.set(x, y, z);
        if (!level.getBlockState(m).is(Blocks.BEDROCK)) {
            level.setBlock(m, state, 2);
        }
    }
}
