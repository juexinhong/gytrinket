import com.gytrinket.gytrinket.core.world.terrain.RuinedTowerBlueprint;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 残塔等轴测预览：把 RuinedTowerBlueprint 写成体素方块，再投影成 2:1 等轴测图。
 * 用法：java TowerPreview <seed> <out.png>
 */
public final class TowerPreview {

    private static final int TW = 10;   // 方块在屏幕上的宽度
    private static final int TH = 5;    // 顶面菱形高度
    private static final int PY = 8;    // 每格高度

    record Block(int x, int y, int z, RuinedTowerBlueprint.Material m) {
    }

    public static void main(String[] args) throws Exception {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 20261018L;
        String out = args.length > 1 ? args[1] : "build/preview/tower.png";

        RuinedTowerBlueprint bp = new RuinedTowerBlueprint(seed);
        Map<Long, Block> map = new HashMap<>();
        bp.build((x, y, z, m) -> {
            long pos = key(x, y, z);
            if (m == RuinedTowerBlueprint.Material.AIR) map.remove(pos);
            else map.put(pos, new Block(x, y, z, m));
        });

        List<Block> blocks = new ArrayList<>(map.values());
        blocks.sort(Comparator.comparingInt((Block b) -> b.x + b.z + b.y));
        System.out.printf("tower: radius=%d height=%d blocks=%d%n", bp.baseRadius(), bp.totalHeight(), blocks.size());

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int maxY = 0;
        for (Block b : blocks) {
            minX = Math.min(minX, b.x);
            maxX = Math.max(maxX, b.x);
            minZ = Math.min(minZ, b.z);
            maxZ = Math.max(maxZ, b.z);
            maxY = Math.max(maxY, b.y);
        }

        int pad = 60;
        int w = (maxX - minX + maxZ - minZ + 6) * TW / 2 + pad * 2;
        int h = (maxX - minX + maxZ - minZ + 6) * TH / 2 + (maxY + 8) * PY + pad * 2;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // 背景：阴沉的战地天空
        GradientPaint sky = new GradientPaint(0, 0, new Color(58, 52, 46), 0, h, new Color(24, 20, 18));
        g.setPaint(sky);
        g.fillRect(0, 0, w, h);

        int ox = pad + (maxZ) * TW / 2;
        int oy = pad + (maxY + 6) * PY;
        boolean flip = args.length > 2 && "1".equals(args[2]);
        if (args.length > 2 && "top".equals(args[2])) {
            renderTop(blocks, out.replace(".png", "-top.png"));
            return;
        }
        for (Block b : blocks) {
            drawBlock(g, flip ? new Block(-b.x, b.y, b.z, b.m) : b, ox, oy);
        }
        g.dispose();
        ImageIO.write(img, "png", new File(out));
        System.out.println("wrote " + out + " (" + w + "x" + h + ")");
    }

    /** 俯视图：每列取最高方块，用材质颜色铺满，用来检查整体布局 */
    private static void renderTop(List<Block> blocks, String out) throws Exception {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Block b : blocks) {
            minX = Math.min(minX, b.x); maxX = Math.max(maxX, b.x);
            minZ = Math.min(minZ, b.z); maxZ = Math.max(maxZ, b.z);
        }
        int pad = 4;
        int w = maxX - minX + pad * 2, h = maxZ - minZ + pad * 2;
        java.util.Map<Long, RuinedTowerBlueprint.Material> top = new java.util.HashMap<>();
        java.util.Map<Long, Integer> topY = new java.util.HashMap<>();
        for (Block b : blocks) {
            long k = ((long) b.x << 32) ^ (b.z & 0xffffffffL);
            if (!topY.containsKey(k) || topY.get(k) < b.y) { topY.put(k, b.y); top.put(k, b.m); }
        }
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w * 4, h * 4, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(30, 26, 24)); g.fillRect(0, 0, w * 4, h * 4);
        for (var e : top.entrySet()) {
            long k = e.getKey();
            int x = (int) (k >> 32), z = (int) k;
            java.awt.Color c = color(e.getValue());
            int y = topY.get(k);
            double shade = 0.75 + 0.35 * Math.min(1.0, y / 180.0);
            g.setColor(new java.awt.Color((int) Math.min(255, c.getRed() * shade), (int) Math.min(255, c.getGreen() * shade), (int) Math.min(255, c.getBlue() * shade)));
            g.fillRect((x - minX + pad) * 4, (z - minZ + pad) * 4, 4, 4);
        }
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", new java.io.File(out));
        System.out.println("wrote " + out + " (" + w * 4 + "x" + h * 4 + ")");
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF);
    }

    private static void drawBlock(Graphics2D g, Block b, int ox, int oy) {
        int cx = ox + (b.x - b.z) * TW / 2;
        int cy = oy - (b.x + b.z) * TH / 2 - b.y * PY;
        Color base = color(b.m);
        // 轻微明暗抖动，避免整面死板
        double jitter = 0.92 + 0.16 * ((Math.abs(hash(b.x, b.y, b.z)) % 100) / 100.0);

        Path2D top = new Path2D.Double();
        top.moveTo(cx, cy - TH / 2.0);
        top.lineTo(cx + TW / 2.0, cy);
        top.lineTo(cx, cy + TH / 2.0);
        top.lineTo(cx - TW / 2.0, cy);
        top.closePath();
        g.setColor(shade(base, 1.12 * jitter));
        g.fill(top);

        Path2D left = new Path2D.Double();
        left.moveTo(cx - TW / 2.0, cy);
        left.lineTo(cx, cy + TH / 2.0);
        left.lineTo(cx, cy + TH / 2.0 + PY);
        left.lineTo(cx - TW / 2.0, cy + PY);
        left.closePath();
        g.setColor(shade(base, 0.78 * jitter));
        g.fill(left);

        Path2D right = new Path2D.Double();
        right.moveTo(cx + TW / 2.0, cy);
        right.lineTo(cx, cy + TH / 2.0);
        right.lineTo(cx, cy + TH / 2.0 + PY);
        right.lineTo(cx + TW / 2.0, cy + PY);
        right.closePath();
        g.setColor(shade(base, 0.62 * jitter));
        g.fill(right);
    }

    private static long hash(int x, int y, int z) {
        long h = x * 73856093L ^ y * 19349663L ^ z * 83492791L;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        return h ^ (h >>> 29);
    }

    private static Color shade(Color c, double k) {
        return new Color(clamp(c.getRed() * k), clamp(c.getGreen() * k), clamp(c.getBlue() * k));
    }

    private static int clamp(double v) {
        return Math.max(0, Math.min(255, (int) v));
    }

    private static Color color(RuinedTowerBlueprint.Material m) {
        return switch (m) {
            case WHITE_BRICK -> new Color(226, 224, 218);
            case WHITE_BLOCK -> new Color(238, 236, 231);
            case WHITE_SMOOTH -> new Color(247, 246, 242);
            case WHITE_POLISHED -> new Color(206, 204, 198);
            case WHITE_STONE -> new Color(218, 216, 209);
            case WHITE_TRIM -> new Color(250, 249, 246);
            case PILLAR -> new Color(232, 230, 224);
            case GILDED -> new Color(214, 178, 80);
            case GLOW -> new Color(150, 236, 222);
            case CRYSTAL -> new Color(170, 124, 226);
            case RUNE -> new Color(72, 48, 92);
            case RUBBLE -> new Color(146, 144, 139);
            case DARK, DARK_STAIR, ROOF, ROOF_STAIR -> new Color(58, 57, 66);
            case WOOD -> new Color(207, 190, 139);
            case LEAVES -> new Color(96, 132, 60);
            case FENCE, TRAPDOOR -> new Color(163, 132, 81);
            case STAIR, SLAB -> new Color(234, 230, 222);
            case CARPET -> new Color(159, 45, 44);
            case LANTERN -> new Color(242, 180, 80);
            case STONE_BRICK -> new Color(150, 148, 142);
            case SMOOTH_STONE -> new Color(190, 188, 182);
            case GLASS, PANE -> new Color(214, 236, 245);
            case BARS -> new Color(120, 120, 124);
            case AIR -> new Color(0, 0, 0);
        };
    }
}
