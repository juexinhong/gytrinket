import com.gytrinket.gytrinket.core.world.terrain.RuinedTowerBlueprint;

import java.util.ArrayList;
import java.util.List;

/** 蓝图诊断：按半径带统计方块数量，确认民居/台地是否真的生成。 */
public final class BlueprintDebug {
    record B(int x, int y, int z, RuinedTowerBlueprint.Material m) {
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 1L;
        RuinedTowerBlueprint bp = new RuinedTowerBlueprint(seed);
        List<B> blocks = new ArrayList<>();
        bp.build((x, y, z, m) -> blocks.add(new B(x, y, z, m)));
        System.out.println("total=" + blocks.size() + " R=" + bp.baseRadius() + " H=" + bp.totalHeight());

        double[] edges = {0, 15, 24, 36, 52, 70, 95, 130};
        int[] solid = new int[edges.length];
        int[] air = new int[edges.length];
        int[] houseBand = new int[edges.length];
        for (B b : blocks) {
            double r = Math.sqrt((double) b.x * b.x + (double) b.z * b.z);
            int idx = edges.length - 1;
            for (int i = 0; i < edges.length - 1; i++) {
                if (r >= edges[i] && r < edges[i + 1]) {
                    idx = i;
                    break;
                }
            }
            if (b.m == RuinedTowerBlueprint.Material.AIR) {
                air[idx]++;
            } else {
                solid[idx]++;
                if (b.y >= 11 && b.y <= 27) {
                    houseBand[idx]++;
                }
            }
        }
        for (int i = 0; i < edges.length; i++) {
            System.out.printf("r %5.1f..%5.1f solid=%6d air=%6d midY=%6d%n",
                    edges[i], i + 1 < edges.length ? edges[i + 1] : 999, solid[i], air[i], houseBand[i]);
        }
    }
}
