import com.gytrinket.gytrinket.core.world.terrain.RuinedTowerBlueprint;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 把手工模型转成 Minecraft 函数（fill 指令），用于在游戏里实际搭建。
 */
public final class FunctionEmitter {

    record Block(int x, int y, int z, RuinedTowerBlueprint.Material m) {
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0]
                : "src/main/resources/data/gytrinket/function/build_tower.mcfunction");

        Map<String, Block> unique = new HashMap<>();
        new RuinedTowerBlueprint(0L).build((x, y, z, m) -> {
            String pos = x + "," + y + "," + z;
            if (m == RuinedTowerBlueprint.Material.AIR) unique.remove(pos);
            else unique.put(pos, new Block(x, y, z, m));
        });
        List<Block> blocks = new ArrayList<>(unique.values());
        blocks.sort((a, b) -> a.y != b.y ? Integer.compare(a.y, b.y)
                : (a.z != b.z ? Integer.compare(a.z, b.z) : Integer.compare(a.x, b.x)));
        System.out.println("blocks=" + blocks.size());

        List<String> commands = new ArrayList<>();
        int i = 0;
        while (i < blocks.size()) {
            Block first = blocks.get(i);
            int j = i + 1;
            while (j < blocks.size()) {
                Block next = blocks.get(j);
                if (next.y == first.y && next.z == first.z && next.m == first.m
                        && next.x == blocks.get(j - 1).x + 1) {
                    j++;
                } else {
                    break;
                }
            }
            Block last = blocks.get(j - 1);
            commands.add(String.format("fill ~%d ~%d ~%d ~%d ~%d ~%d %s",
                    first.x, first.y, first.z, last.x, last.y, last.z, first.m.blockId()));
            i = j;
        }
        // 先清出建造场地（相对坐标；地面起建，避免悬空和树穿模）
        List<String> prelude = new ArrayList<>();
        for (int yy = 0; yy < 28; yy += 4) {
            prelude.add(String.format("fill ~-38 ~%d ~-38 ~38 ~%d ~38 minecraft:air", yy, yy + 3));
        }
        commands.addAll(0, prelude);
        System.out.println("commands=" + commands.size());

        Files.createDirectories(out.toAbsolutePath().getParent());
        StringBuilder sb = new StringBuilder(commands.size() * 64);
        for (String c : commands) {
            sb.append(c).append('\n');
        }
        Files.writeString(out, sb.toString(), java.nio.charset.StandardCharsets.UTF_8);
        System.out.println("wrote " + out.toAbsolutePath());
    }
}
