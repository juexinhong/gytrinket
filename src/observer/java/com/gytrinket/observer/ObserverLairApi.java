package com.gytrinket.observer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.gytrinket.gytrinket.core.world.GlaucusLairPiece;
import com.gytrinket.gytrinket.core.world.terrain.GlaucusLairLayout;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 蓝龙巢穴（GLA1/GLA2）与精细建筑迭代辅助 API：
 * <ul>
 *   <li>{@code /lair/place}：直接从磁盘或类路径热铺设 glaucus_lair.bin 到运行中世界（支持局部裁剪与自动连接楼梯/墙/玻璃板）；</li>
 *   <li>{@code /lair/export}：从世界直接导出并校验 GLA1/GLA2 模板，返回精细度统计；</li>
 *   <li>{@code /blocks}：高速批量放置/填充/替换方块，内置 4 向/8 向对称及原生 BlockState 旋转镜像与自动形态连接；</li>
 *   <li>{@code /slice}：导出任意 X/Y/Z 切片 ASCII 图或小区域完整方块清单，方便检查局部构造与朝向。</li>
 * </ul>
 */
final class ObserverLairApi {

    private static final int MAGIC_GLA1 = 0x474C4131;
    private static final int MAGIC_GLA2 = 0x474C4132;
    private static final int EXTENT = GlaucusLairLayout.OUTER_EXTENT;
    private static final int WIDTH = EXTENT * 2 + 1;
    private static final int BOTTOM = -5;
    private static final int TOP = 64;
    private static final int HEIGHT = TOP - BOTTOM + 1;
    private static final int SKIP_GLA1 = 255;
    private static final int SKIP = 0xFFFF;
    private static final String DEFAULT_RESOURCE = "/data/gytrinket/structure/glaucus_lair.bin";
    private static final String DEFAULT_REL_PATH = "src/main/resources/data/gytrinket/structure/glaucus_lair.bin";
    private static final String BEACON_STATE = "gytrinket:glaucus_summon_beacon";
    private static final int MAX_BATCH_OPS = 50_000;
    private static final int MAX_BATCH_BLOCKS = 400_000;

    private ObserverLairApi() {
    }

    /** 热铺设 glaucus_lair.bin（支持 GLA1 与 GLA2，支持局部裁剪与 fixShapes 自动形态连接）。 */
    static String placeLair(MinecraftServer server, ServerLevel level, Map<String, String> query) {
        long startNs = System.nanoTime();
        int cx = intParam(query, "cx", 0);
        int cy = intParam(query, "cy", 80);
        int cz = intParam(query, "cz", 0);
        int rx0 = clamp(intParam(query, "rx0", -EXTENT), -EXTENT, EXTENT);
        int rx1 = clamp(intParam(query, "rx1", EXTENT), -EXTENT, EXTENT);
        int rz0 = clamp(intParam(query, "rz0", -EXTENT), -EXTENT, EXTENT);
        int rz1 = clamp(intParam(query, "rz1", EXTENT), -EXTENT, EXTENT);
        if (rx0 > rx1) {
            int t = rx0; rx0 = rx1; rx1 = t;
        }
        if (rz0 > rz1) {
            int t = rz0; rz0 = rz1; rz1 = t;
        }
        boolean clearSkip = Boolean.parseBoolean(query.getOrDefault("clear", "false"));
        boolean fixShapes = Boolean.parseBoolean(query.getOrDefault("fixShapes", "false"));
        String fileArg = query.get("file");

        byte[] compressed;
        String sourceDesc;
        try {
            Path resolved = resolveInputPath(server, fileArg);
            if (resolved != null && Files.isRegularFile(resolved)) {
                compressed = Files.readAllBytes(resolved);
                sourceDesc = resolved.toAbsolutePath().normalize().toString();
            } else if (fileArg != null && !fileArg.isBlank()) {
                throw new IllegalArgumentException("lair template file not found: " + fileArg);
            } else {
                try (InputStream raw = GlaucusLairPiece.class.getResourceAsStream(DEFAULT_RESOURCE)) {
                    if (raw == null) {
                        throw new IOException("missing resource " + DEFAULT_RESOURCE);
                    }
                    compressed = raw.readAllBytes();
                    sourceDesc = "classpath:" + DEFAULT_RESOURCE;
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("failed to read lair file: " + e.getMessage(), e);
        }

        String format;
        BlockState[] palette;
        char[] data;
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(compressed)))) {
            int magic = in.readInt();
            if (magic == MAGIC_GLA1) {
                format = "GLA1";
            } else if (magic == MAGIC_GLA2) {
                format = "GLA2";
            } else {
                throw new IOException("unsupported magic: 0x" + Integer.toHexString(magic));
            }
            int fileExtent = in.readUnsignedByte();
            int fileBottom = in.readByte();
            int fileTop = in.readByte();
            if (fileExtent != EXTENT || fileBottom != BOTTOM || fileTop != TOP) {
                throw new IOException("header dimensions mismatch: extent=" + fileExtent
                        + " bottom=" + fileBottom + " top=" + fileTop);
            }
            HolderLookup<Block> lookup = level.holderLookup(Registries.BLOCK);
            int paletteSize = magic == MAGIC_GLA1 ? in.readUnsignedByte() : in.readUnsignedShort();
            palette = new BlockState[paletteSize];
            for (int i = 0; i < paletteSize; i++) {
                palette[i] = BlockStateParser.parseForBlock(lookup, in.readUTF(), false).blockState();
            }
            int cellCount = WIDTH * WIDTH * HEIGHT;
            data = new char[cellCount];
            if (magic == MAGIC_GLA1) {
                byte[] rawBytes = new byte[cellCount];
                in.readFully(rawBytes);
                for (int i = 0; i < cellCount; i++) {
                    int v = rawBytes[i] & 0xFF;
                    data[i] = (char) (v == SKIP_GLA1 ? SKIP : v);
                }
            } else {
                byte[] rawBytes = new byte[cellCount * 2];
                in.readFully(rawBytes);
                for (int i = 0; i < cellCount; i++) {
                    data[i] = (char) (((rawBytes[i * 2] & 0xFF) << 8) | (rawBytes[i * 2 + 1] & 0xFF));
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("failed to parse lair template: " + e.getMessage(), e);
        }

        int minY = Math.max(level.getMinBuildHeight() + 1, cy + BOTTOM);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, cy + TOP);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        int changed = 0;

        for (int rx = rx0; rx <= rx1; rx++) {
            for (int rz = rz0; rz <= rz1; rz++) {
                int base = ((rx + EXTENT) * WIDTH + (rz + EXTENT)) * HEIGHT;
                for (int y = minY; y <= maxY; y++) {
                    int mat = data[base + (y - cy - BOTTOM)] & 0xFFFF;
                    BlockState target;
                    if (mat == SKIP) {
                        if (!clearSkip) {
                            continue;
                        }
                        target = air;
                    } else {
                        target = palette[mat];
                    }
                    cursor.set(cx + rx, y, cz + rz);
                    BlockState old = level.getBlockState(cursor);
                    if (old != target) {
                        level.setBlock(cursor, target, Block.UPDATE_CLIENTS);
                        changed++;
                    }
                }
            }
        }

        int fixedShapes = 0;
        if (fixShapes) {
            fixedShapes = fixConnectableShapes(level,
                    cx + rx0, minY, cz + rz0,
                    cx + rx1, maxY, cz + rz1);
        }

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("format", format);
        out.addProperty("source", sourceDesc);
        out.addProperty("cx", cx);
        out.addProperty("cy", cy);
        out.addProperty("cz", cz);
        out.addProperty("states", palette.length);
        out.addProperty("changed", changed);
        out.addProperty("fixedShapes", fixedShapes);
        out.addProperty("ms", elapsedMs);
        return out.toString();
    }

    /** 从世界导出并校验 GLA1/GLA2 蓝龙巢穴模板，自动统计精细化方块数量。 */
    static String exportLair(MinecraftServer server, ServerLevel level, Map<String, String> query) {
        long startNs = System.nanoTime();
        int cx = intParam(query, "cx", 0);
        int cy = intParam(query, "cy", 80);
        int cz = intParam(query, "cz", 0);
        boolean fixShapes = Boolean.parseBoolean(query.getOrDefault("fixShapes", "true"));
        boolean strict = Boolean.parseBoolean(query.getOrDefault("strict", "true"));
        String outArg = query.get("out");

        int fixedShapes = 0;
        if (fixShapes) {
            fixedShapes = fixConnectableShapes(level,
                    cx - EXTENT, cy + BOTTOM, cz - EXTENT,
                    cx + EXTENT, cy + TOP, cz + EXTENT);
        }

        List<String> palette = new ArrayList<>();
        Map<String, Integer> paletteMap = new HashMap<>();
        palette.add("minecraft:air");
        paletteMap.put("minecraft:air", 0);

        char[] data = new char[WIDTH * WIDTH * HEIGHT];
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int nonAirBlocks = 0;
        int beaconCount = 0;
        boolean beaconAtOrigin = false;
        int missingDeckCells = 0;
        int stairCount = 0;
        int slabCount = 0;
        int wallCount = 0;
        int paneCount = 0;
        int detailAccents = 0;

        for (int rx = -EXTENT; rx <= EXTENT; rx++) {
            for (int rz = -EXTENT; rz <= EXTENT; rz++) {
                int base = ((rx + EXTENT) * WIDTH + (rz + EXTENT)) * HEIGHT;
                boolean occupied = false;
                for (int ry = BOTTOM; ry <= TOP; ry++) {
                    cursor.set(cx + rx, cy + ry, cz + rz);
                    BlockState state = level.getBlockState(cursor);
                    int cellIdx = base + (ry - BOTTOM);
                    if (state.isAir()) {
                        data[cellIdx] = occupied ? (char) 0 : (char) SKIP;
                        continue;
                    }
                    occupied = true;
                    nonAirBlocks++;
                    String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                    String stateStr = ObserverRenderer.stateString(state);
                    if (BEACON_STATE.equals(id)) {
                        beaconCount++;
                        if (rx == 0 && ry == 2 && rz == 0) {
                            beaconAtOrigin = true;
                        }
                    }
                    if (state.getBlock() instanceof StairBlock) {
                        stairCount++;
                    } else if (id.endsWith("_slab")) {
                        slabCount++;
                    } else if (state.getBlock() instanceof WallBlock) {
                        wallCount++;
                    } else if (state.getBlock() instanceof IronBarsBlock) {
                        paneCount++;
                    } else if (id.endsWith("_trapdoor") || id.endsWith("_rod") || id.endsWith("_pillar")
                            || id.endsWith("_chain") || id.endsWith("_lantern") || id.endsWith("_fence")) {
                        detailAccents++;
                    }

                    Integer matIdx = paletteMap.get(stateStr);
                    if (matIdx == null) {
                        matIdx = palette.size();
                        if (matIdx >= SKIP) {
                            throw new IllegalStateException("palette overflow: > 65534 distinct blockstates");
                        }
                        palette.add(stateStr);
                        paletteMap.put(stateStr, matIdx);
                    }
                    data[cellIdx] = (char) matIdx.intValue();
                }
                if (rx * rx + rz * rz <= GlaucusLairLayout.ARENA_RADIUS * GlaucusLairLayout.ARENA_RADIUS) {
                    int deckMat = data[base + (0 - BOTTOM)] & 0xFFFF;
                    if (deckMat == SKIP || deckMat == 0) {
                        missingDeckCells++;
                    }
                }
            }
        }

        if (strict) {
            if (beaconCount != 1 || !beaconAtOrigin) {
                throw new IllegalArgumentException("strict validation failed: expected exactly 1 "
                        + BEACON_STATE + " at relative (0,2,0), found count=" + beaconCount + ", atOrigin=" + beaconAtOrigin);
            }
            if (missingDeckCells > 0) {
                throw new IllegalArgumentException("strict validation failed: missing deck blocks for r<=100 at y=0: "
                        + missingDeckCells + " cells");
            }
        }

        boolean useGla2 = palette.size() > SKIP_GLA1;
        byte[] compressed;
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(256 * 1024);
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(baos))) {
                out.writeInt(useGla2 ? MAGIC_GLA2 : MAGIC_GLA1);
                out.writeByte(EXTENT);
                out.writeByte(BOTTOM);
                out.writeByte(TOP);
                if (useGla2) {
                    out.writeShort(palette.size());
                } else {
                    out.writeByte(palette.size());
                }
                for (String stateStr : palette) {
                    out.writeUTF(stateStr);
                }
                if (useGla2) {
                    byte[] buf = new byte[data.length * 2];
                    for (int i = 0; i < data.length; i++) {
                        int v = data[i] & 0xFFFF;
                        buf[i * 2] = (byte) ((v >>> 8) & 0xFF);
                        buf[i * 2 + 1] = (byte) (v & 0xFF);
                    }
                    out.write(buf);
                } else {
                    byte[] buf = new byte[data.length];
                    for (int i = 0; i < data.length; i++) {
                        int v = data[i] & 0xFFFF;
                        buf[i] = (byte) (v == SKIP ? SKIP_GLA1 : v);
                    }
                    out.write(buf);
                }
            }
            compressed = baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("failed to encode lair binary: " + e.getMessage(), e);
        }

        Path outPath = resolveOutputPath(server, outArg);
        try {
            if (outPath.getParent() != null) {
                Files.createDirectories(outPath.getParent());
            }
            Files.write(outPath, compressed);
        } catch (IOException e) {
            throw new RuntimeException("failed to write lair binary to " + outPath + ": " + e.getMessage(), e);
        }

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        result.addProperty("format", useGla2 ? "GLA2" : "GLA1");
        result.addProperty("path", outPath.toAbsolutePath().normalize().toString());
        result.addProperty("bytes", compressed.length);
        result.addProperty("states", palette.size());
        result.addProperty("blocks", nonAirBlocks);
        result.addProperty("stairs", stairCount);
        result.addProperty("slabs", slabCount);
        result.addProperty("walls", wallCount);
        result.addProperty("panes", paneCount);
        result.addProperty("detailAccents", detailAccents);
        result.addProperty("beaconCount", beaconCount);
        result.addProperty("beaconAtOrigin", beaconAtOrigin);
        result.addProperty("missingDeckCells", missingDeckCells);
        result.addProperty("fixedShapes", fixedShapes);
        result.addProperty("ms", elapsedMs);
        return result.toString();
    }

    /**
     * 高速批量放置/填充/替换方块，支持 4 向/8 向对称并自动旋转/镜像 BlockState。
     * <p>
     * POST body 每行一条指令（忽略空行和 # 注释）：
     * <ul>
     *   <li>{@code set x y z <blockstate>}</li>
     *   <li>{@code fill x0 y0 z0 x1 y1 z1 <blockstate>}</li>
     *   <li>{@code replace x0 y0 z0 x1 y1 z1 <matchIdOrState> <newBlockstate>}</li>
     *   <li>{@code fixshapes x0 y0 z0 x1 y1 z1}</li>
     * </ul>
     */
    static String batchBlocks(ServerLevel level, Map<String, String> query, String body) {
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("empty batch body");
        }
        long startNs = System.nanoTime();
        boolean relative = Boolean.parseBoolean(query.getOrDefault("relative", "false"));
        int cx = intParam(query, "cx", 0);
        int cy = intParam(query, "cy", 0);
        int cz = intParam(query, "cz", 0);
        String symMode = query.getOrDefault("sym", "none").toLowerCase(Locale.ROOT);
        boolean fixShapes = Boolean.parseBoolean(query.getOrDefault("fixShapes", "true"));
        List<SymTransform> transforms = symmetryTransforms(symMode);

        HolderLookup<Block> lookup = level.holderLookup(Registries.BLOCK);
        Map<String, BlockState> stateCache = new HashMap<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        int minModX = Integer.MAX_VALUE, minModY = Integer.MAX_VALUE, minModZ = Integer.MAX_VALUE;
        int maxModX = Integer.MIN_VALUE, maxModY = Integer.MIN_VALUE, maxModZ = Integer.MIN_VALUE;
        int ops = 0;
        int placed = 0;
        int changed = 0;

        String[] lines = body.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (++ops > MAX_BATCH_OPS) {
                throw new IllegalArgumentException("too many operations in single batch (max " + MAX_BATCH_OPS + ")");
            }
            String[] tokens = line.split("\\s+");
            String op = tokens[0].toLowerCase(Locale.ROOT);
            switch (op) {
                case "set" -> {
                    if (tokens.length < 5) {
                        throw new IllegalArgumentException("bad set syntax: " + line);
                    }
                    int x = Integer.parseInt(tokens[1]) + (relative ? cx : 0);
                    int y = Integer.parseInt(tokens[2]) + (relative ? cy : 0);
                    int z = Integer.parseInt(tokens[3]) + (relative ? cz : 0);
                    BlockState baseState = parseCachedState(lookup, stateCache, tokens[4]);
                    for (SymTransform tf : transforms) {
                        if (++placed > MAX_BATCH_BLOCKS) {
                            throw new IllegalArgumentException("batch exceeded max block limit " + MAX_BATCH_BLOCKS);
                        }
                        int wx = tf.tx(x, z, cx, cz);
                        int wz = tf.tz(x, z, cx, cz);
                        BlockState transformed = tf.apply(baseState);
                        cursor.set(wx, y, wz);
                        if (level.getBlockState(cursor) != transformed) {
                            level.setBlock(cursor, transformed, Block.UPDATE_CLIENTS);
                            changed++;
                        }
                        minModX = Math.min(minModX, wx); maxModX = Math.max(maxModX, wx);
                        minModY = Math.min(minModY, y);  maxModY = Math.max(maxModY, y);
                        minModZ = Math.min(minModZ, wz); maxModZ = Math.max(maxModZ, wz);
                    }
                }
                case "fill", "replace" -> {
                    boolean isReplace = op.equals("replace");
                    if (tokens.length < (isReplace ? 9 : 8)) {
                        throw new IllegalArgumentException("bad " + op + " syntax: " + line);
                    }
                    int ax = Integer.parseInt(tokens[1]) + (relative ? cx : 0);
                    int ay = Integer.parseInt(tokens[2]) + (relative ? cy : 0);
                    int az = Integer.parseInt(tokens[3]) + (relative ? cz : 0);
                    int bx = Integer.parseInt(tokens[4]) + (relative ? cx : 0);
                    int by = Integer.parseInt(tokens[5]) + (relative ? cy : 0);
                    int bz = Integer.parseInt(tokens[6]) + (relative ? cz : 0);
                    int x0 = Math.min(ax, bx), x1 = Math.max(ax, bx);
                    int y0 = Math.min(ay, by), y1 = Math.max(ay, by);
                    int z0 = Math.min(az, bz), z1 = Math.max(az, bz);
                    String matchSpec = isReplace ? tokens[7] : null;
                    boolean matchHasProps = matchSpec != null && matchSpec.contains("[");
                    BlockState matchState = matchHasProps ? parseCachedState(lookup, stateCache, matchSpec) : null;
                    BlockState newState = parseCachedState(lookup, stateCache, tokens[isReplace ? 8 : 7]);

                    for (SymTransform tf : transforms) {
                        BlockState transformedNew = tf.apply(newState);
                        BlockState transformedMatch = matchState != null ? tf.apply(matchState) : null;
                        for (int x = x0; x <= x1; x++) {
                            for (int z = z0; z <= z1; z++) {
                                int wx = tf.tx(x, z, cx, cz);
                                int wz = tf.tz(x, z, cx, cz);
                                for (int y = y0; y <= y1; y++) {
                                    if (++placed > MAX_BATCH_BLOCKS) {
                                        throw new IllegalArgumentException("batch exceeded max block limit " + MAX_BATCH_BLOCKS);
                                    }
                                    cursor.set(wx, y, wz);
                                    BlockState old = level.getBlockState(cursor);
                                    if (isReplace) {
                                        if (transformedMatch != null) {
                                            if (old != transformedMatch) {
                                                continue;
                                            }
                                        } else {
                                            String oldId = BuiltInRegistries.BLOCK.getKey(old.getBlock()).toString();
                                            if (!oldId.equals(matchSpec)) {
                                                continue;
                                            }
                                        }
                                    }
                                    if (old != transformedNew) {
                                        level.setBlock(cursor, transformedNew, Block.UPDATE_CLIENTS);
                                        changed++;
                                    }
                                }
                                minModX = Math.min(minModX, wx); maxModX = Math.max(maxModX, wx);
                                minModZ = Math.min(minModZ, wz); maxModZ = Math.max(maxModZ, wz);
                            }
                        }
                        minModY = Math.min(minModY, y0); maxModY = Math.max(maxModY, y1);
                    }
                }
                case "fixshapes" -> {
                    if (tokens.length < 7) {
                        throw new IllegalArgumentException("bad fixshapes syntax: " + line);
                    }
                    int ax = Integer.parseInt(tokens[1]) + (relative ? cx : 0);
                    int ay = Integer.parseInt(tokens[2]) + (relative ? cy : 0);
                    int az = Integer.parseInt(tokens[3]) + (relative ? cz : 0);
                    int bx = Integer.parseInt(tokens[4]) + (relative ? cx : 0);
                    int by = Integer.parseInt(tokens[5]) + (relative ? cy : 0);
                    int bz = Integer.parseInt(tokens[6]) + (relative ? cz : 0);
                    minModX = Math.min(minModX, Math.min(ax, bx)); maxModX = Math.max(maxModX, Math.max(ax, bx));
                    minModY = Math.min(minModY, Math.min(ay, by)); maxModY = Math.max(maxModY, Math.max(ay, by));
                    minModZ = Math.min(minModZ, Math.min(az, bz)); maxModZ = Math.max(maxModZ, Math.max(az, bz));
                    fixShapes = true;
                }
                default -> throw new IllegalArgumentException("unknown batch op: " + op);
            }
        }

        int fixedShapes = 0;
        if (fixShapes && minModX <= maxModX) {
            fixedShapes = fixConnectableShapes(level,
                    minModX - 1, Math.max(level.getMinBuildHeight() + 1, minModY - 1), minModZ - 1,
                    maxModX + 1, Math.min(level.getMaxBuildHeight() - 1, maxModY + 1), maxModZ + 1);
        }

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("sym", symMode);
        out.addProperty("ops", ops);
        out.addProperty("evaluated", placed);
        out.addProperty("changed", changed);
        out.addProperty("fixedShapes", fixedShapes);
        out.addProperty("ms", elapsedMs);
        return out.toString();
    }

    /** 2D 切片（ASCII + 图例）或小区域完整方块清单导出，用于快速检查塔柱/拱门/浮晶细节。 */
    static String sliceJson(ServerLevel level, Map<String, String> query) {
        String mode = query.getOrDefault("mode", "ascii").toLowerCase(Locale.ROOT);
        boolean includeStates = Boolean.parseBoolean(query.getOrDefault("states", "true"));
        if (mode.equals("list")) {
            int x0 = intParam(query, "x0", 0);
            int y0 = intParam(query, "y0", 0);
            int z0 = intParam(query, "z0", 0);
            int x1 = intParam(query, "x1", x0);
            int y1 = intParam(query, "y1", y0);
            int z1 = intParam(query, "z1", z0);
            int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
            int minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
            int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
            int limit = clamp(intParam(query, "limit", 4000), 1, 20000);
            boolean skipAir = Boolean.parseBoolean(query.getOrDefault("skipAir", "true"));

            JsonArray entries = new JsonArray();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            boolean truncated = false;
            outer:
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        pos.set(x, y, z);
                        BlockState state = level.getBlockState(pos);
                        if (skipAir && state.isAir()) {
                            continue;
                        }
                        if (entries.size() >= limit) {
                            truncated = true;
                            break outer;
                        }
                        String repr = includeStates
                                ? ObserverRenderer.stateString(state)
                                : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                        entries.add(x + " " + y + " " + z + " " + repr);
                    }
                }
            }
            JsonObject out = new JsonObject();
            out.addProperty("mode", "list");
            out.addProperty("count", entries.size());
            out.addProperty("truncated", truncated);
            out.add("blocks", entries);
            return out.toString();
        }

        // mode=ascii: axis=y|x|z, at=<slice coord>, u0..u1, v0..v1
        String axis = query.getOrDefault("axis", "y").toLowerCase(Locale.ROOT);
        int at = intParam(query, "at", 80);
        int u0 = intParam(query, "u0", -20);
        int u1 = intParam(query, "u1", 20);
        int v0 = intParam(query, "v0", -20);
        int v1 = intParam(query, "v1", 20);
        if (u0 > u1) { int t = u0; u0 = u1; u1 = t; }
        if (v0 > v1) { int t = v0; v0 = v1; v1 = t; }
        if ((u1 - u0 + 1) > 256 || (v1 - v0 + 1) > 256) {
            throw new IllegalArgumentException("slice dimensions must be <= 256x256");
        }

        final String symbols = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz!@#$%^&*()-+=<>?/;:,~";
        Map<String, Character> legend = new LinkedHashMap<>();
        JsonArray rows = new JsonArray();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        // For vertical slices (x/z), print top-down (v from v1 down to v0) so ASCII matches visual elevation
        boolean reverseV = !axis.equals("y");
        int vStart = reverseV ? v1 : v0;
        int vEnd = reverseV ? v0 : v1;
        int vStep = reverseV ? -1 : 1;

        for (int v = vStart; reverseV ? v >= vEnd : v <= vEnd; v += vStep) {
            StringBuilder row = new StringBuilder(u1 - u0 + 1);
            for (int u = u0; u <= u1; u++) {
                switch (axis) {
                    case "y" -> pos.set(u, at, v);
                    case "x" -> pos.set(at, v, u);
                    case "z" -> pos.set(u, v, at);
                    default -> throw new IllegalArgumentException("axis must be x, y, or z");
                }
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) {
                    row.append('.');
                } else {
                    String repr = includeStates
                            ? ObserverRenderer.stateString(state)
                            : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                    Character ch = legend.get(repr);
                    if (ch == null) {
                        int idx = legend.size();
                        ch = idx < symbols.length() ? symbols.charAt(idx) : '?';
                        legend.put(repr, ch);
                    }
                    row.append(ch);
                }
            }
            rows.add(row.toString());
        }

        JsonObject legendObj = new JsonObject();
        legendObj.addProperty(".", "minecraft:air");
        for (Map.Entry<String, Character> e : legend.entrySet()) {
            legendObj.addProperty(String.valueOf(e.getValue()), e.getKey());
        }
        JsonObject out = new JsonObject();
        out.addProperty("mode", "ascii");
        out.addProperty("axis", axis);
        out.addProperty("at", at);
        out.addProperty("uAxis", axis.equals("x") ? "z" : "x");
        out.addProperty("vAxis", axis.equals("y") ? "z" : "y");
        out.addProperty("u0", u0);
        out.addProperty("u1", u1);
        out.addProperty("v0", v0);
        out.addProperty("v1", v1);
        out.add("legend", legendObj);
        out.add("rows", rows);
        return out.toString();
    }

    /** 自动刷新区域内所有楼梯、石墙、玻璃板、铁栏杆、栅栏的相邻形态连接（inner/outer 拐角与四向连边）。 */
    static int fixConnectableShapes(ServerLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int fixed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();
        Direction[] dirs = Direction.values();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    pos.set(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    Block block = state.getBlock();
                    if (!(block instanceof StairBlock || block instanceof WallBlock
                            || block instanceof IronBarsBlock || block instanceof FenceBlock)) {
                        continue;
                    }
                    BlockState updated = state;
                    for (Direction dir : dirs) {
                        neighborPos.setWithOffset(pos, dir);
                        BlockState neighborState = level.getBlockState(neighborPos);
                        updated = updated.updateShape(dir, neighborState, level, pos, neighborPos);
                    }
                    if (updated != state) {
                        level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
                        fixed++;
                    }
                }
            }
        }
        return fixed;
    }

    private static BlockState parseCachedState(HolderLookup<Block> lookup, Map<String, BlockState> cache, String spec) {
        BlockState cached = cache.get(spec);
        if (cached != null) {
            return cached;
        }
        try {
            BlockState parsed = BlockStateParser.parseForBlock(lookup, spec, false).blockState();
            cache.put(spec, parsed);
            return parsed;
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid blockstate '" + spec + "': " + e.getMessage());
        }
    }

    private static Path resolveInputPath(MinecraftServer server, String fileArg) {
        if (fileArg != null && !fileArg.isBlank()) {
            Path p = Path.of(fileArg);
            if (p.isAbsolute() && Files.exists(p)) {
                return p;
            }
            Path base = server.getServerDirectory();
            Path rel1 = base.resolve(fileArg);
            if (Files.exists(rel1)) {
                return rel1;
            }
            if (base.getParent() != null) {
                Path rel2 = base.getParent().resolve(fileArg);
                if (Files.exists(rel2)) {
                    return rel2;
                }
            }
            return p;
        }
        Path base = server.getServerDirectory();
        Path c1 = base.resolve(DEFAULT_REL_PATH);
        if (Files.isRegularFile(c1)) {
            return c1;
        }
        if (base.getParent() != null) {
            Path c2 = base.getParent().resolve(DEFAULT_REL_PATH);
            if (Files.isRegularFile(c2)) {
                return c2;
            }
        }
        return null;
    }

    private static Path resolveOutputPath(MinecraftServer server, String outArg) {
        Path base = server.getServerDirectory();
        if (outArg != null && !outArg.isBlank()) {
            Path p = Path.of(outArg);
            if (p.isAbsolute()) {
                return p;
            }
            // If running in run/, resolve project-relative paths starting with src/ against parent directory
            if ((outArg.startsWith("src/") || outArg.startsWith("src\\"))
                    && base.getParent() != null && Files.isDirectory(base.getParent().resolve("src"))) {
                return base.getParent().resolve(outArg);
            }
            return base.resolve(outArg);
        }
        if (base.getParent() != null && Files.isDirectory(base.getParent().resolve("src"))) {
            return base.getParent().resolve(DEFAULT_REL_PATH);
        }
        return base.resolve("obs_glaucus_lair.bin");
    }

    private static int intParam(Map<String, String> query, String name, int fallback) {
        String raw = query.get(name);
        return (raw == null || raw.isBlank()) ? fallback : Integer.parseInt(raw);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private record SymTransform(Mirror mirror, Rotation rotation) {
        int tx(int x, int z, int cx, int cz) {
            int dx = x - cx;
            int dz = z - cz;
            if (mirror == Mirror.FRONT_BACK) {
                dx = -dx;
            } else if (mirror == Mirror.LEFT_RIGHT) {
                dz = -dz;
            }
            return cx + switch (rotation) {
                case NONE -> dx;
                case CLOCKWISE_90 -> -dz;
                case CLOCKWISE_180 -> -dx;
                case COUNTERCLOCKWISE_90 -> dz;
            };
        }

        int tz(int x, int z, int cx, int cz) {
            int dx = x - cx;
            int dz = z - cz;
            if (mirror == Mirror.FRONT_BACK) {
                dx = -dx;
            } else if (mirror == Mirror.LEFT_RIGHT) {
                dz = -dz;
            }
            return cz + switch (rotation) {
                case NONE -> dz;
                case CLOCKWISE_90 -> dx;
                case CLOCKWISE_180 -> -dz;
                case COUNTERCLOCKWISE_90 -> -dx;
            };
        }

        BlockState apply(BlockState state) {
            BlockState s = mirror == Mirror.NONE ? state : state.mirror(mirror);
            return rotation == Rotation.NONE ? s : s.rotate(rotation);
        }
    }

    private static List<SymTransform> symmetryTransforms(String symMode) {
        return switch (symMode) {
            case "none", "1", "" -> List.of(new SymTransform(Mirror.NONE, Rotation.NONE));
            case "mirrorx" -> List.of(
                    new SymTransform(Mirror.NONE, Rotation.NONE),
                    new SymTransform(Mirror.FRONT_BACK, Rotation.NONE));
            case "mirrorz" -> List.of(
                    new SymTransform(Mirror.NONE, Rotation.NONE),
                    new SymTransform(Mirror.LEFT_RIGHT, Rotation.NONE));
            case "4", "rot4" -> List.of(
                    new SymTransform(Mirror.NONE, Rotation.NONE),
                    new SymTransform(Mirror.NONE, Rotation.CLOCKWISE_90),
                    new SymTransform(Mirror.NONE, Rotation.CLOCKWISE_180),
                    new SymTransform(Mirror.NONE, Rotation.COUNTERCLOCKWISE_90));
            case "8", "d4", "oct" -> List.of(
                    new SymTransform(Mirror.NONE, Rotation.NONE),
                    new SymTransform(Mirror.NONE, Rotation.CLOCKWISE_90),
                    new SymTransform(Mirror.NONE, Rotation.CLOCKWISE_180),
                    new SymTransform(Mirror.NONE, Rotation.COUNTERCLOCKWISE_90),
                    new SymTransform(Mirror.FRONT_BACK, Rotation.NONE),
                    new SymTransform(Mirror.FRONT_BACK, Rotation.CLOCKWISE_90),
                    new SymTransform(Mirror.FRONT_BACK, Rotation.CLOCKWISE_180),
                    new SymTransform(Mirror.FRONT_BACK, Rotation.COUNTERCLOCKWISE_90));
            default -> throw new IllegalArgumentException("unknown sym mode: " + symMode + " (use none|4|8|mirrorx|mirrorz)");
        };
    }
}
