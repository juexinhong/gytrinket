package com.gytrinket.gytrinket.core.world;

import com.google.gson.JsonParser;
import com.gytrinket.gytrinket.client.world.CloudTopology;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Check the shipped cache through the same column lookup and block decoder used in worldgen. */
public final class GoldenIslandRegression {
    private GoldenIslandRegression() {}

    public static void run() {
        checkEmissiveModel("golden_leaves");
        checkEmissiveModel("gilded_lamp");
        checkEmissiveModel("archive_standard");
        height(-9, -159, 44);  // Northern landing. The block below the player is Y45.
        block(-9, 45, -159, "minecraft:stone_bricks");
        block(-9, 46, -159, "minecraft:air");
        block(-8, 45, -158, "minecraft:stone_brick_stairs[facing=north]");
        height(-3, -151, 43);  // The lower lookout remains accessible.
        block(9, 50, -145, "gytrinket:archive_standard");
        height(-76, 2, 31);
        height(-76, -36, 31);
        height(-190, 0, 32);
        height(0, 271, TownTemplatePlacer.OUTSIDE);
        height(-289, 0, TownTemplatePlacer.OUTSIDE);
        // The upper stairs and the needle carry the high bit of the packed GIS2 record.
        block(-76, 172, 2, "minecraft:gilded_blackstone");
        block(-72, 213, 12, "minecraft:stone_brick_stairs[facing=east,half=bottom]");
        block(-73, 232, 9, "minecraft:stone_bricks");
        block(-73, 233, 9, "minecraft:air");
        block(-68, 258, 18, "minecraft:gold_block");
        block(-68, 2, 18, "minecraft:air"); // Would be overwritten by a truncated 8-bit height.
        block(-76, 33, -39, "minecraft:air");
        // Full width of the low arch. The old hollow cloud met the threshold here.
        for (int x = -80; x <= -72; x++) {
            for (int y = 33; y <= 37; y++) {
                block(x, y, -46, "minecraft:air");
                block(x, y, -47, "minecraft:air");
            }
        }
        block(-76, 32, -48, "minecraft:stone_bricks");
        block(-76, 33, -48, "minecraft:air");
        block(-76, 72, -45, "minecraft:stone_bricks");
        block(-76, 73, -39, "minecraft:air");
        // The last arch pass must leave the amber transom above the high door.
        block(-76, 89, -39, "gytrinket:amber_glass");
        block(-76, 83, -39, "minecraft:stone_brick_wall[up=true]");
        block(-14, 64, -64, "minecraft:stone_bricks");
        block(-56, 60, -64, "minecraft:stone_bricks");
        block(-61, 44, -80, "minecraft:polished_andesite");
        block(-48, 59, -67, "minecraft:stripped_dark_oak_log[axis=x]");
        block(-51, 57, -80, "gytrinket:gilded_lamp");
        block(-61, 49, -78, "gytrinket:gilded_lamp");
        block(8, 47, -103, "gytrinket:gilded_lamp");
        block(8, 46, -103, "minecraft:air");
        // The bookshop glazing is set into the wall, clear on the inside.
        block(16, 47, -101, "gytrinket:amber_glass_pane[east=true,west=true]");
        block(16, 49, -101, "gytrinket:star_glass_pane[east=true,west=true]");
        block(16, 47, -100, "minecraft:air");
        block(19, 48, -111, "gytrinket:amber_glass_pane[north=true,south=true]");
        block(18, 48, -111, "minecraft:air");
        block(9, 44, -93, "minecraft:oak_stairs[facing=west]");
        // The lower ward descends eleven steps off the original viaduct.
        for (int i = 0; i < 11; i++) {
            block(-3, 32 - i, -6 - i, "minecraft:stone_brick_stairs[facing=south]");
            block(-3, 34 - i, -6 - i, "minecraft:air");
        }
        block(-3, 21, -17, "minecraft:stone_bricks");
        block(-25, 21, -39, "minecraft:polished_andesite");
        block(-25, 42, -45, "minecraft:deepslate_tile_stairs[facing=south]");
        // Walkable entries to the fourth gallery from opposite sides of the town.
        for (int x : new int[]{-42, -110}) {
            block(x, 112, 2, "minecraft:polished_andesite");
            block(x, 113, 2, "minecraft:air");
        }
        block(23, 84, -17, "minecraft:polished_andesite");
        block(183, 168, -31, "minecraft:stone_bricks");
        block(128, 149, -6, "minecraft:polished_andesite");
        // All banks use real chunk records, including the sunlit cap above Y191.
        block(-38, 16, -48, "gytrinket:cloud_shadow");
        block(-51, 16, -50, "gytrinket:cloud_shadow");
        block(-37, 48, -53, "gytrinket:cloud_lilac");
        block(-45, 41, -51, "gytrinket:cloud_lilac");
        block(-38, 25, -48, "gytrinket:cloud_silver");
        block(107, 190, -12, "gytrinket:cloud_shadow");
        block(106, 188, -18, "gytrinket:cloud_shadow");
        block(98, 189, -20, "gytrinket:cloud_shadow");
        block(107, 239, -12, "gytrinket:cloud_silver");
        block(149, 214, -7, "gytrinket:cloud_lilac");
        block(149, 216, -7, "gytrinket:cloud_wisp");
        block(149, 211, -17, "gytrinket:cloud_pearl");
        // No air gap or far inner wall behind the translucent outer surface.
        boolean[] column = new boolean[51];
        TownTemplatePlacer.visitChunk(107 >> 4, -12 >> 4, (x, y, z, state) -> {
            if (x == 107 && z == -12 && y >= 189 && y <= 239) {
                column[y - 189] = TownTemplatePlacer.stateName(state).startsWith("gytrinket:cloud_");
            }
        });
        for (int i = 0; i < column.length; i++) {
            if (!column[i]) throw new AssertionError("Cloud gap at Y" + (189 + i));
        }
        checkCloudGroups();
        block(-3, 44, -151, "minecraft:stone_bricks");
        for (int x = -70; x <= -2; x++) {
            if (TownTemplatePlacer.ground(x, -64) >= 0) {
                throw new AssertionError("Terrain collides with suspended street at " + x);
            }
        }
        for (int x = -288; x < 288; x++) {
            for (int z = -288; z < 288; z++) {
                int h = TownTemplatePlacer.ground(x, z);
                if ((x*x + z*z > 270*270) != (h == TownTemplatePlacer.OUTSIDE)) {
                    throw new AssertionError("Wrong city boundary at " + x + "," + z);
                }
            }
        }
    }

    private static void checkCloudGroups() {
        List<CloudTopology.Section> parts = new ArrayList<>();
        record Source(int x, int y, int z, int[] rows) {}
        List<Source> occupied = new ArrayList<>();
        for (int cz = -18; cz < 18; cz++) for (int cx = -18; cx < 18; cx++) {
            int[][] sections = new int[24][];
            TownTemplatePlacer.visitChunk(cx, cz, (x, y, z, state) -> {
                if (!TownTemplatePlacer.stateName(state).startsWith("gytrinket:cloud_")) return;
                int i = (y + 64) >> 4;
                if (sections[i] == null) sections[i] = new int[256];
                sections[i][((y & 15) << 4) | (z & 15)] |= 1 << (x & 15);
            });
            for (int i = 0; i < sections.length; i++) {
                if (sections[i] == null) continue;
                parts.add(new CloudTopology.Section(cx, i-4, cz, sections[i]));
                occupied.add(new Source(cx << 4, (i-4) << 4, cz << 4, sections[i]));
            }
        }
        CloudTopology.Grid grid = CloudTopology.build(parts);
        if (grid == null || grid.groups() != 44) throw new AssertionError("Unexpected island cloud groups");
        Set<Integer> groups = new HashSet<>();
        int blocks = 0;
        for (Source src : occupied) {
            for (int k = 0; k < 4096; k++) {
                int x = src.x() + (k & 15), y = src.y() + (k >> 8), z = src.z() + ((k >> 4) & 15);
                int group = grid.groupAt(x, y, z);
                boolean expected = (src.rows()[k >> 4] & 1 << (k & 15)) != 0;
                if ((group != 0) != expected) throw new AssertionError("Cloud lookup " + x + "," + y + "," + z);
                if (!expected) continue;
                blocks++;
                groups.add(group);
                checkNeighbor(group, grid.groupAt(x + 1, y, z));
                checkNeighbor(group, grid.groupAt(x, y + 1, z));
                checkNeighbor(group, grid.groupAt(x, y, z + 1));
                float[] data = grid.data();
                if (x-grid.x() < data[group] || x-grid.x() >= data[group+3] ||
                        y-grid.y() < data[group+1] || y-grid.y() >= data[group+4] ||
                        z-grid.z() < data[group+2] || z-grid.z() >= data[group+5]) {
                    throw new AssertionError("Cloud outside its traversal bounds");
                }
            }
        }
        if (blocks != 698306 || groups.size() != 44) throw new AssertionError("Wrong cloud count");
        // Actual bank seen through a lower wisp at the quay. They must not hide one another.
        int near = grid.groupAt(-32,57,-55), far = grid.groupAt(-18,56,-32);
        if (near == 0 || far == 0 || near == far) throw new AssertionError("Merged distant clouds");
        System.out.println("Clouds " + groups.size() + " groups, " + blocks + " blocks, "
                + grid.data().length * 4 + " bytes of visibility data");
        checkCloudEdits();
    }

    private static void checkNeighbor(int group, int adjacent) {
        if (adjacent != 0 && group != adjacent) throw new AssertionError("Split connected cloud");
    }

    private static void checkCloudEdits() {
        if (CloudTopology.build(List.of()) != null) throw new AssertionError("Empty grid must be inactive");
        // A bridge at the corner of four chunks. Diagonal contact alone never merges clouds.
        int[] left = new int[256], right = new int[256], key = new int[256];
        left[15] = 1 << 15;
        right[0] = 1;
        key[15] = 1;
        var first = new CloudTopology.Section(-1, 0, -1, left);
        var second = new CloudTopology.Section(0, 0, 0, right);
        var bridge = new CloudTopology.Section(0, 0, -1, key);
        for (int phase = 0; phase < 3; phase++) {
            boolean joined = phase == 1;
            var grid = CloudTopology.build(joined ? List.of(second, bridge, first) : List.of(first, second));
            if (grid.groups() != (joined ? 1 : 2) ||
                    (grid.groupAt(-1,0,-1) == grid.groupAt(0,0,0)) != joined ||
                    (grid.groupAt(0,0,-1) > 0) != joined ||
                    grid.groupAt(-1,0,0) != 0 || grid.groupAt(-17,0,0) != 0) {
                throw new AssertionError("Bridge edit did not split/join correctly");
            }
        }
        // All voxel cells are isolated. Tests 2,048 distinct components in one section,
        // negative Y and no accidental X/Z row wrap in the flood fill.
        int[] checker = new int[256];
        for (int i=0; i<256; i++) checker[i] = ((i ^ (i >> 4)) & 1) == 0 ? 0x5555 : 0xAAAA;
        var sparse = CloudTopology.build(List.of(new CloudTopology.Section(0, -1, 0, checker)));
        if (sparse.groups() != 2048 || sparse.groupAt(0,-16,0) == 0 || sparse.groupAt(1,-16,0) != 0) {
            throw new AssertionError("Diagonal clouds connected");
        }
    }

    private static void checkEmissiveModel(String name) {
        String file = "/assets/gytrinket/models/block/" + name + ".json";
        try (var stream = GoldenIslandRegression.class.getResourceAsStream(file)) {
            if (stream == null) throw new AssertionError("Missing model " + file);
            var model = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            int lit = 0;
            for (var element : model.getAsJsonArray("elements")) {
                var part = element.getAsJsonObject();
                if (part.has("forge_data")) throw new AssertionError("Legacy Forge model data in " + file);
                if (!part.has("neoforge_data")) continue;
                var light = part.getAsJsonObject("neoforge_data");
                if (light.get("block_light").getAsInt() > 0 && light.get("sky_light").getAsInt() > 0
                        && !light.get("ambient_occlusion").getAsBoolean()) lit++;
            }
            if (lit == 0) throw new AssertionError("Missing NeoForge light data in " + file);
        } catch (IOException ex) {
            throw new AssertionError("Cannot read " + file, ex);
        }
    }

    private static void block(int x, int y, int z, String expected) {
        String[] found = {"minecraft:air"};
        TownTemplatePlacer.visitChunk(x >> 4, z >> 4, (bx, by, bz, state) -> {
            if (bx == x && by == y && bz == z) found[0] = TownTemplatePlacer.stateName(state);
        });
        if (!expected.equals(found[0])) {
            throw new AssertionError("Block at " + x + "," + y + "," + z + " was " + found[0]);
        }
    }

    private static void height(int x, int z, int expected) {
        int h = TownTemplatePlacer.ground(x, z);
        if (h != expected) throw new AssertionError("Ground at " + x + "," + z + " was " + h);
    }
}
