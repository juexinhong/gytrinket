import com.gytrinket.gytrinket.core.world.terrain.RuinedTowerBlueprint;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 直接写出 Minecraft 结构文件（.nbt），绕开 /structure save 的 48 格限制。
 * 结构是手工定稿模型，不含运行时生成。
 */
public final class StructureNbtEmitter {

    record Block(int x, int y, int z, RuinedTowerBlueprint.Material m) {
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0]
                : "src/main/resources/data/gytrinket/structure/arcane_tower.nbt");

        Map<String, Block> unique = new LinkedHashMap<>();
        new RuinedTowerBlueprint(0L).build((x, y, z, m) -> {
            String pos = x + "," + y + "," + z;
            if (m == RuinedTowerBlueprint.Material.AIR) unique.remove(pos);
            else unique.put(pos, new Block(x, y, z, m));
        });
        List<Block> blocks = new ArrayList<>(unique.values());

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Block b : blocks) {
            minX = Math.min(minX, b.x); maxX = Math.max(maxX, b.x);
            minY = Math.min(minY, b.y); maxY = Math.max(maxY, b.y);
            minZ = Math.min(minZ, b.z); maxZ = Math.max(maxZ, b.z);
        }

        Map<String, Integer> paletteIndex = new LinkedHashMap<>();
        for (Block b : blocks) {
            paletteIndex.putIfAbsent(b.m.blockId(), paletteIndex.size());
        }

        int sizeX = maxX - minX + 1;
        int sizeY = maxY - minY + 1;
        int sizeZ = maxZ - minZ + 1;
        System.out.printf("blocks=%d size=%dx%dx%d palette=%d%n",
                blocks.size(), sizeX, sizeY, sizeZ, paletteIndex.size());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bytes);
        d.writeByte(10);
        d.writeUTF("");
        writeInt(d, "DataVersion", 3955);
        writeIntList(d, "size", new int[]{sizeX, sizeY, sizeZ});

        d.writeByte(9);
        d.writeUTF("palette");
        d.writeByte(10);
        d.writeInt(paletteIndex.size());
        for (String id : paletteIndex.keySet()) {
            d.writeByte(8);
            d.writeUTF("Name");
            d.writeUTF(id);
            d.writeByte(0);
        }

        d.writeByte(9);
        d.writeUTF("blocks");
        d.writeByte(10);
        d.writeInt(blocks.size());
        for (Block b : blocks) {
            d.writeByte(9);
            d.writeUTF("pos");
            d.writeByte(3);
            d.writeInt(3);
            d.writeInt(b.x - minX);
            d.writeInt(b.y - minY);
            d.writeInt(b.z - minZ);
            d.writeByte(3);
            d.writeUTF("state");
            d.writeInt(paletteIndex.get(b.m.blockId()));
            d.writeByte(0);
        }

        d.writeByte(9);
        d.writeUTF("entities");
        d.writeByte(10);
        d.writeInt(0);
        d.writeByte(0);
        d.flush();

        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, bytes.toByteArray());
        System.out.println("wrote " + out.toAbsolutePath() + " (" + bytes.size() + " bytes)");

        // 顺便记下模型的 minY，结构放置时用来对齐地面
        System.out.println("minY=" + minY + " maxY=" + maxY);
    }

    static void writeInt(DataOutputStream d, String name, int v) throws IOException {
        d.writeByte(3);
        d.writeUTF(name);
        d.writeInt(v);
    }

    static void writeIntList(DataOutputStream d, String name, int[] values) throws IOException {
        d.writeByte(9);
        d.writeUTF(name);
        d.writeByte(3);
        d.writeInt(values.length);
        for (int v : values) {
            d.writeInt(v);
        }
    }
}
