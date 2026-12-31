import com.gytrinket.gytrinket.core.world.terrain.BattlefieldTerrain;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 离线地形预览：把 BattlefieldTerrain 直接渲染成 PNG，用于调参。
 * 用法：java Preview <seed> <sizeBlocks> <pixelsPerBlock> <outDir> [prefix]
 */
public final class Preview {

    public static void main(String[] args) throws Exception {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 20261018L;
        int size = args.length > 1 ? Integer.parseInt(args[1]) : 1024;
        int ppb = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        String outDir = args.length > 3 ? args[3] : "build/preview";
        String prefix = args.length > 4 ? args[4] : "battlefield";
        new File(outDir).mkdirs();

        BattlefieldTerrain terrain = new BattlefieldTerrain(seed);
        int px = size * ppb;
        int origin = -size / 2;

        double[][] h = new double[px][px];
        double[][] crater = new double[px][px];
        double[][] rim = new double[px][px];
        double[][] ejecta = new double[px][px];
        double[][] zone = new double[px][px];
        long t0 = System.nanoTime();
        for (int i = 0; i < px; i++) {
            for (int j = 0; j < px; j++) {
                BattlefieldTerrain.Sample s = terrain.sample(origin + i / (double) ppb, origin + j / (double) ppb);
                h[i][j] = s.height();
                crater[i][j] = s.crater();
                rim[i][j] = s.rim();
                ejecta[i][j] = s.ejecta();
                zone[i][j] = s.zone();
            }
        }
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        System.out.printf("sampled %dx%d in %d ms (%.1f us/col)%n", px, px, ms, ms * 1000.0 / (px * (double) px));

        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE, sum = 0;
        for (double[] col : h) {
            for (double v : col) {
                min = Math.min(min, v);
                max = Math.max(max, v);
                sum += v;
            }
        }
        System.out.printf("height min=%.1f max=%.1f mean=%.1f%n", min, max, sum / (px * (double) px));

        ImageIO.write(renderMap(h, crater, rim, ejecta, zone, ppb), "png",
                new File(outDir, prefix + "-top.png"));
        ImageIO.write(renderSection(terrain, size), "png", new File(outDir, prefix + "-section.png"));
        System.out.println("wrote " + outDir + "/" + prefix + "-top.png");
    }

    private static BufferedImage renderMap(double[][] h, double[][] crater, double[][] rim,
                                           double[][] ejecta, double[][] zone, int ppb) {
        int px = h.length;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_RGB);
        double lightX = -0.55, lightZ = -0.62, lightY = 0.56;
        for (int i = 0; i < px; i++) {
            for (int j = 0; j < px; j++) {
                double hx = h[Math.min(px - 1, i + 1)][j] - h[Math.max(0, i - 1)][j];
                double hz = h[i][Math.min(px - 1, j + 1)] - h[i][Math.max(0, j - 1)];
                double nx = -hx / (2.0 / ppb);
                double nz = -hz / (2.0 / ppb);
                double len = Math.sqrt(nx * nx + 1.0 + nz * nz);
                double shade = (nx * lightX + lightY + nz * lightZ) / len;
                shade = Math.max(0.30, Math.min(1.20, 0.55 + shade * 0.80));

                double c = crater[i][j];
                double rm = rim[i][j];
                double ej = ejecta[i][j];
                double z = zone[i][j];
                double hh = h[i][j];
                double r, g, b;

                if (c > 0.58) {
                    double k = Math.min(1.0, (c - 0.58) / 0.42);
                    r = lerp(96, 62, k);
                    g = lerp(94, 60, k);
                    b = lerp(90, 58, k);
                } else if (c > 0.22) {
                    double k = (c - 0.22) / 0.36;
                    r = lerp(176, 118, k);
                    g = lerp(174, 116, k);
                    b = lerp(168, 112, k);
                } else if (rm > 0.10) {
                    double k = Math.min(1.0, (rm - 0.10) / 0.32);
                    r = lerp(186, 226, k);
                    g = lerp(184, 223, k);
                    b = lerp(176, 213, k);
                } else if (ej > 0.08) {
                    double k = Math.min(1.0, (ej - 0.08) / 0.35);
                    r = lerp(176, 202, k);
                    g = lerp(174, 200, k);
                    b = lerp(166, 191, k);
                } else {
                    // 死寂的灰白基岩：孤岛最亮，环带最暗，外围居中
                    double base = z < 0.6 ? 214.0 : (z < 1.6 ? 160.0 : 190.0);
                    double t = Math.min(1.0, Math.max(0.0, (hh - 20.0) / 70.0));
                    r = base - 26.0 * (1.0 - t);
                    g = base - 24.0 * (1.0 - t);
                    b = base - 22.0 * (1.0 - t);
                }
                // 高程明暗：低处压暗，高处提亮，便于看区块高差
                double hy = Math.min(1.0, Math.max(0.0, (hh + 60.0) / 120.0));
                double hShade = 0.62 + 0.45 * hy;
                r *= hShade;
                g *= hShade;
                b *= hShade;
                // 冷调偏蓝，压掉暖色
                r *= 0.985;
                b *= 1.045;
                img.setRGB(i, j, (clamp(r * shade) << 16) | (clamp(g * shade) << 8) | clamp(b * shade));
            }
        }
        return img;
    }

    private static BufferedImage renderSection(BattlefieldTerrain terrain, int size) {
        int w = size;
        int hgt = 300;
        int lowY = -60, highY = 80;
        BufferedImage img = new BufferedImage(w, hgt, BufferedImage.TYPE_INT_RGB);
        int z = 0;
        for (int i = 0; i < w; i++) {
            double x = -size / 2.0 + i;
            double top = terrain.sample(x, z).height();
            int topRow = (int) (hgt - (top - lowY) / (double) (highY - lowY) * hgt);
            for (int y = 0; y < hgt; y++) {
                if (y > topRow) {
                    int shade = (int) (190 - 50.0 * y / hgt);
                    img.setRGB(i, y, (clamp(shade * 0.92) << 16) | (clamp(shade * 0.93) << 8) | clamp(shade * 0.95));
                } else {
                    img.setRGB(i, y, 0x20201F);
                }
            }
        }
        return img;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static int clamp(double v) {
        return Math.max(0, Math.min(255, (int) v));
    }
}
