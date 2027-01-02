package com.gytrinket.shared.display;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.io.IOException;

public final class SuperModulePaletteRegression {
    private SuperModulePaletteRegression() {}

    public static void run() {
        checkColor(0, 0, 0xFFFF9191);
        checkColor(0, 128, 0xFF91FFFF);
        checkColor(1_000_000_000L, 120, 0xFFFF9191);
        for (int fps : new int[]{60, 144}) {
            int previous = SuperModulePalette.argb(0, 0);
            for (int frame = 1; frame <= 7 * fps; frame++) {
                long nanos = frame * 1_000_000_000L / fps;
                float hue = -120f * frame / (256 * fps);
                int current = checkColor(nanos, 0, Color.HSBtoRGB(hue, 110f / 255, 1f));
                if (current == previous) throw new AssertionError("Frozen tint at " + fps + " fps, frame " + frame);
                previous = current;
                checkColor(nanos + 6_400_000_000L, 0, current);
            }
        }
        for (String name : new String[]{"apex_apparatus", "charged_shield", "furnace_core", "grudge", "infuse"}) {
            checkTexture("/assets/gytrinket/textures/item/" + name + "_module.png");
        }
    }

    private static int checkColor(long nanos, int offset, int expected) {
        int actual = SuperModulePalette.argb(nanos, offset);
        if (actual >>> 24 != 255) throw new AssertionError("Tint must be opaque");
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((actual >> shift & 255) - (expected >> shift & 255)) > 1) {
                throw new AssertionError("Tint at " + nanos + " ns, offset " + offset
                        + " expected " + Integer.toHexString(expected) + ", got " + Integer.toHexString(actual));
            }
        }
        return actual;
    }

    private static void checkTexture(String path) {
        var resources = SuperModulePaletteRegression.class;
        if (resources.getResource(path + ".mcmeta") != null) throw new AssertionError("Animated texture " + path);
        try (var input = resources.getResourceAsStream(path)) {
            if (input == null) throw new AssertionError("Missing " + path);
            var image = ImageIO.read(input);
            if (image == null || image.getWidth() != image.getHeight()) throw new AssertionError("Expected a square PNG " + path);
            boolean black = false, white = false;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = image.getRGB(x, y);
                    if (pixel >>> 24 == 0) continue;
                    if ((pixel & 0xFFFFFF) != (pixel & 255) * 0x010101) throw new AssertionError("Colored pixel in " + path);
                    black |= pixel == 0xFF000000;
                    white |= pixel == 0xFFFFFFFF;
                }
            }
            if (!black || !white) throw new AssertionError("Expected black background and white highlights in " + path);
        } catch (IOException e) {
            throw new AssertionError(path, e);
        }
    }
}
