package com.gytrinket.gytrinket.core.world;

import com.google.gson.JsonParser;
import com.gytrinket.gytrinket.client.world.CloudTopology;
import com.gytrinket.gytrinket.core.world.terrain.BattlefieldTerrain;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Check the shipped city through the same block decoder used in worldgen. */
public final class GoldenIslandRegression {
    private GoldenIslandRegression() {}

    public static void run() {
        checkEmissiveModel("golden_leaves");
        checkEmissiveModel("gilded_lamp");
        checkEmissiveModel("archive_standard");
        checkSuspension();
        checkNorthGate();
        checkEaves();
        block(-9, 45, -159, "minecraft:stone_bricks");
        block(-9, 46, -159, "minecraft:air");
        block(-8, 45, -158, "minecraft:stone_brick_stairs[facing=north]");
        block(9, 50, -145, "gytrinket:archive_standard");
        // The upper stairs and tower carry the high bit of the packed GIS3 record.
        block(-76, 172, 2, "gytrinket:inlaid_slate");
        block(-72, 213, 12, "minecraft:stone_brick_stairs[facing=east,half=bottom]");
        block(-73, 232, 9, "minecraft:stone_bricks");
        block(-73, 233, 9, "minecraft:air");
        block(-68, 257, 18, "minecraft:smooth_stone");
        block(-68, 258, 18, "minecraft:air");
        block(-68, 1, 18, "minecraft:air"); // Truncating Y257 would put the top stone here.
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
        // The former gold ornaments leave the tile ridges exposed.
        block(39, 60, -108, "minecraft:deepslate_tile_stairs[facing=north]");
        block(39, 61, -108, "minecraft:air");
        block(39, 62, -108, "minecraft:air");
        block(39, 63, -108, "minecraft:air");
        block(-122, 57, -43, "minecraft:air"); // Invisible light beside a stair ridge.
        block(21, 71, -161, "minecraft:deepslate_tiles");
        block(21, 72, -161, "minecraft:air");
        block(-22, 35, -85, "minecraft:air");
        // Keep the inset stone, the slab end, and the stonework of the academy and gate.
        block(61, 66, -78, "minecraft:chiseled_stone_bricks");
        block(52, 73, -159, "minecraft:chiseled_stone_bricks");
        block(-57, 68, -157, "minecraft:chiseled_stone_bricks");
        block(-10, 82, -171, "minecraft:chiseled_stone_bricks");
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
            int local = y - TownTemplatePlacer.LIFT;
            if (x == 107 && z == -12 && local >= 189 && local <= 239) {
                column[local - 189] = TownTemplatePlacer.stateName(state).startsWith("gytrinket:cloud_");
            }
        });
        for (int i = 0; i < column.length; i++) {
            if (!column[i]) throw new AssertionError("Cloud gap at Y" + (189 + i));
        }
        checkCloudGroups();
    }

    private static void checkEaves() {
        // Both pitches on the reading hall and the transverse gable must
        // finish at the stair itself, including the side facing the bridge.
        for (int side : new int[]{-1, 1}) {
            String alongX = side < 0 ? "east" : "west";
            String alongZ = side < 0 ? "south" : "north";
            for (int d = 1; d <= 6; d++) {
                int x = 27 + side * d;
                block(x, 68 - d, -117, "minecraft:polished_andesite_stairs[facing=" + alongX + "]");
                block(x, 69 - d, -117, "minecraft:air");
            }
            for (int d = 1; d <= 4; d++) {
                int z = -110 + side * d;
                block(21, 69 - d, z, "minecraft:polished_andesite_stairs[facing=" + alongZ + "]");
                block(21, 70 - d, z, "minecraft:air");
            }
            block(-134 + side * 2, 76, -40, "minecraft:air");
        }
        // Check every course of the two T junctions, not just the end posts.
        for (int x = 22; x <= 27; x++) {
            block(x, 68, -110, "minecraft:deepslate_tiles");
            block(x, 69, -110, "minecraft:deepslate_tile_slab");
        }
        for (int x = 22; x <= 31; x++) block(x, 75, -82, "minecraft:deepslate_tiles");
        String right = "minecraft:deepslate_tile_stairs[facing=east,shape=inner_right]";
        String left = "minecraft:deepslate_tile_stairs[facing=east,shape=inner_left]";
        for (int d = 1; d <= 4; d++) {
            block(27 - d, 68 - d, -110 - d, right);
            block(27 - d, 68 - d, -110 + d, d == 4 ? "minecraft:polished_andesite_stairs[facing=east]" : left);
            block(31 - d, 75 - d, -82 + d, left);
        }
        block(30, 74, -83, right);
        block(20, 64, -113, "minecraft:polished_andesite_stairs[facing=east,half=top]");
        block(20, 65, -113, "minecraft:lantern");
        block(-27, 69, -22, "minecraft:deepslate_tile_stairs[facing=east,half=bottom]");
        block(-23, 73, -17, "minecraft:air");
        block(-84, 93, -35, "minecraft:air");
        block(-113, 112, -13, "minecraft:smooth_stone");
        block(-113, 113, -13, "minecraft:smooth_stone_slab");
        block(11, 55, -103, "minecraft:air"); // Shop
        block(-73, 49, -144, "minecraft:air"); // Academy
        block(-8, 35, -117, "minecraft:deepslate_tile_stairs[facing=east,shape=inner_right]");
        block(-23, 43, -42, "minecraft:deepslate_tile_stairs[facing=north]");
        block(4, 23, -122, "minecraft:deepslate_tile_stairs[facing=south]");

        // A ridge can cross chunk boundaries. Collect its tiles before
        // checking neighbours so that a lone cap anywhere fails the test.
        record Tile(int x, int y, int z) {}
        Set<Tile> tiles = new HashSet<>();
        for (int cz = -18; cz < 18; cz++) for (int cx = -18; cx < 18; cx++) {
            TownTemplatePlacer.visitChunk(cx, cz, (x, y, z, state) -> {
                if ("minecraft:deepslate_tile_slab".equals(TownTemplatePlacer.stateName(state))) {
                    tiles.add(new Tile(x, y, z));
                }
            });
        }
        for (Tile t : tiles) {
            if (!tiles.contains(new Tile(t.x()-1, t.y(), t.z())) && !tiles.contains(new Tile(t.x()+1, t.y(), t.z()))
                    && !tiles.contains(new Tile(t.x(), t.y(), t.z()-1)) && !tiles.contains(new Tile(t.x(), t.y(), t.z()+1))) {
                throw new AssertionError("Isolated ridge cap " + t);
            }
        }
    }

    // The builders use local elevations. Only the decoder adds the lift.
    private static void checkNorthGate() {
        for (int x = -4; x <= 0; x++) {
            for (int z = -192; z <= -153; z++) {
                int y = z < -185 ? 225 + z : z < -183 ? 39 : z < -177 ? 223 + z :
                        z <= -159 ? 45 : -113 - z;
                if (z >= -158 || z <= -178 && z != -184 && z != -185) {
                    String dir = z >= -158 ? "north" : "south";
                    block(x, y, z, "minecraft:stone_brick_stairs[facing=" + dir + "]");
                }
                walk(x, y, z);
            }
        }
        for (int x = -16; x <= 31; x++) walk(x, 39, -151);
        for (int x = -16; x <= 12; x++) walk(x, 39, -169);
        for (int x = -46; x <= 41; x++) walk(x, 32, -195);
        for (int x = -8; x <= 4; x++) walk(x, 59, -169);
        for (int x = 141; x <= 164; x++) walk(x, 32, -164);
        for (int z = -164; z <= -141; z++) walk(164, 32, z);
        for (int z = 166; z <= 194; z++) {
            block(25, 227-z, z, "minecraft:stone_brick_stairs[facing=north]");
            walk(25, 227-z, z);
        }
    }

    private static void checkSuspension() {
        Set<String> materials = new HashSet<>();
        int[] bottom = new int[576*576];
        Arrays.fill(bottom, 320);
        for (int cz = -18; cz < 18; cz++) for (int cx = -18; cx < 18; cx++) {
            TownTemplatePlacer.visitChunk(cx, cz, (x, y, z, state) -> {
                materials.add(TownTemplatePlacer.stateName(state));
                int i = (z + 288)*576 + x + 288;
                bottom[i] = Math.min(bottom[i], y);
                if (y >= 320 || y < 40 || x == -9 && z == -159 && y > 101)
                    throw new AssertionError("Outside cloud city or above arrival " + x + "," + y + "," + z);
            });
        }
        for (String state : materials) {
            String id = state.split("\\[", 2)[0];
            if (id.matches("minecraft:(lightning_rod|gilded_blackstone|copper_block|.*_ore|ancient_debris|"
                    + "budding_amethyst|(raw_)?(iron|gold|coal|diamond|emerald|lapis|redstone|netherite|amethyst)_block)")) {
                throw new AssertionError("Unexpected storage block or old roof ornament in the city: " + id);
            }
        }
        BattlefieldTerrain other = new BattlefieldTerrain(17012001);
        BattlefieldTerrain terrain = new BattlefieldTerrain(42);
        int low = 320, high = -64, varied = 0, clearance = 320;
        for (int i = 0; i < bottom.length; i++) {
            if (bottom[i] == 320) continue;
            int x = i % 576 - 288, z = i / 576 - 288;
            int h = (int) Math.floor(terrain.height(x, z));
            int h2 = (int) Math.floor(other.height(x, z));
            // Allow a one-block loose rock above the sampled surface.
            clearance = Math.min(clearance, bottom[i] - Math.max(h, h2) - 2);
            if (x*x + z*z < 150*150) {
                low = Math.min(low, h);
                high = Math.max(high, h);
                if (h != h2) varied++;
            }
        }
        if (clearance < 20 || high - low < 20 || varied < 30000)
            throw new AssertionError("Terrain clearance " + clearance + ", relief " + (high-low) + ", varied " + varied);
        System.out.println("Cloud city minimum clearance " + clearance + " blocks. Central relief " + (high-low));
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
        if (grid == null || grid.groups() != 52) throw new AssertionError("Unexpected island cloud groups");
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
        if (blocks != 972308 || groups.size() != 52) throw new AssertionError("Wrong cloud count");
        if (grid.data().length * Float.BYTES > 2 * blocks) {
            throw new AssertionError("Cloud visibility texture exceeds two bytes per cloud block");
        }
        // Actual bank seen through a lower wisp at the quay. They must not hide one another.
        int near = grid.groupAt(-32,57 + TownTemplatePlacer.LIFT,-55);
        int far = grid.groupAt(-18,56 + TownTemplatePlacer.LIFT,-32);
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

        // Holes on both sides of each 24-bit channel boundary in a single connected tile.
        int[] rows = new int[256];
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) rows[y * 16 + z] = 15;
        for (int bit : new int[]{0, 23, 24, 47, 48, 63}) {
            rows[(bit >> 4) * 16 + ((bit >> 2) & 3)] &= ~(1 << (bit & 3));
        }
        rows[0] |= 1 << 10;
        var packed = CloudTopology.build(List.of(new CloudTopology.Section(0, 0, 0, rows)));
        int body = packed.groupAt(1, 0, 0), single = packed.groupAt(10, 0, 0);
        if (packed.groups() != 2 || body == 0 || single == 0 || body == single || ((body | single) & 3) != 0) {
            throw new AssertionError("Invalid cloud group addresses");
        }
        for (int i = 0; i < 64; i++) {
            int x = i & 3, y = i >> 4, z = (i >> 2) & 3;
            int expected = (rows[y * 16 + z] & (1 << x)) == 0 ? 0 : body;
            if (packed.groupAt(x, y, z) != expected) throw new AssertionError("Corrupt cloud mask at bit " + i);
        }
        int[] bounds = {10, 0, 0, 11, 1, 1};
        for (int i = 0; i < bounds.length; i++) {
            if (packed.data()[single + i] != bounds[i]) throw new AssertionError("Incorrect bounds for one cloud block");
        }
    }

    private static String stateAt(int x, int y, int z) {
        String[] found = {"minecraft:air"};
        TownTemplatePlacer.visitChunk(x >> 4, z >> 4, (bx, by, bz, state) -> {
            if (bx == x && by == y + TownTemplatePlacer.LIFT && bz == z) found[0] = TownTemplatePlacer.stateName(state);
        });
        return found[0];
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
        String actual = stateAt(x,y,z);
        if (!expected.equals(actual)) {
            throw new AssertionError("Block at " + x + "," + y + "," + z + " was " + actual);
        }
    }

    private static void walk(int x, int y, int z) {
        String floor = stateAt(x,y,z);
        if (floor.equals("minecraft:air") || floor.startsWith("gytrinket:cloud_"))
            throw new AssertionError("Missing pavement at " + x + "," + y + "," + z);
        block(x, y+1, z, "minecraft:air");
        block(x, y+2, z, "minecraft:air");
    }
}
