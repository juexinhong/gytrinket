package com.gytrinket.gytrinket.client.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.gytrinket.gytrinket.client.GoldenLeavesColor.CloudTint;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.mojang.blaze3d.shaders.BlendMode;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** No GL context or external shader pack is required to check the source transformations. */
public final class CloudRenderingRegression {
    private CloudRenderingRegression() {}

    public static void run() {
        checkCloudTints();
        checkVignetteBlend();
        String fragment = "#version 150\nout vec4 outputColor; void main(void) { outputColor = vec4(1.0); }";
        String result = CloudShader.extend(fragment, false, false);
        if (!result.contains("gyCloudHidden()") || !result.contains("outputColor = vec4(1.0)")
                || result.contains("gl_FragDepth") || !result.equals(CloudShader.extend(result, false, false))) {
            throw new AssertionError("Cloud filtering must preserve the original terrain pass and run only once");
        }
        String vertex = "#version 150\nvoid main() { gl_Position = vec4(0.0); }";
        String fallback = CloudShader.extend(vertex, true, false);
        if (!fallback.contains("gyCloudRay = vec4(0.0)") || fallback.contains("ChunkOffset")
                || CloudShader.supported(vertex, fragment)) {
            throw new AssertionError("Unknown terrain format must keep normal transparency");
        }
        String attributes = "in vec3 Position; uniform vec3 ChunkOffset; in vec2 UV0; ";
        String vanilla = CloudShader.extend(attributes + vertex, true, false);
        if (!vanilla.contains("gyCloudVertex(Position + ChunkOffset, UV0)")) {
            throw new AssertionError("Missing vanilla cloud position");
        }
        String rubidium = "vec3 _vert_position, u_RegionOffset; vec2 _vert_tex_diffuse_coord; int _draw_id;"
                + "struct ChunkData { vec4 offset; }; uniform ChunkData Chunks[256];" + vertex;
        if (!CloudShader.supported(rubidium, fragment)
                || !CloudShader.extend(rubidium, true, true).contains("Chunks[_draw_id].offset.xyz")
                || CloudShader.supported(rubidium.replace("Chunks", "Other"), fragment)) {
            throw new AssertionError("Rubidium 0.6 needs the draw-specific chunk translation");
        }
        String unrecognized = "void main(){ float cloudDepth = 0.0; genericFog(cloudDepth); }";
        if (!unrecognized.equals(CloudShader.guardSkyClouds(unrecognized))) {
            throw new AssertionError("Unrelated sky programs must be unchanged");
        }
        String test = "void main(){ float cloudLinearDepth = 1.; clouds = GetClouds(cloudLinearDepth, eye); }";
        String guarded = CloudShader.guardSkyClouds(test);
        if (!guarded.contains("if (!gyIslandBlockClouds)") || !guarded.contains("GetClouds(")
                || !guarded.equals(CloudShader.guardSkyClouds(guarded))) {
            throw new AssertionError("The dimension guard must be conditional and idempotent");
        }
        for (String value : new String[]{"0.25", ".5", "0.75", "1.0", "0.02", "1.5"}) {
            ShaderModCompat.updateDepthViewport("vec2 ViewProjectionDownscaling(vec2 p) {return p * "
                    + value + " - vec2(0.0); }");
            float scale = Float.parseFloat(value);
            if (ShaderModCompat.depthViewportScale() != (scale > 1.0F || scale < 0.1F ? 1.0F : scale)) {
                throw new AssertionError("Unexpected depth viewport scale for " + value);
            }
        }
        ShaderModCompat.updateDepthViewport("");
        if (ShaderModCompat.depthViewportScale() != 1.0F) throw new AssertionError("Viewport reset failed");
    }

    private static void checkCloudTints() {
        JsonObject model = json("/assets/gytrinket/models/block/cloud.json");
        JsonObject cube = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        if (!"minecraft:translucent".equals(model.get("render_type").getAsString())
                || model.get("ambientocclusion").getAsBoolean() || cube.get("shade").getAsBoolean()) {
            throw new AssertionError("Cloud faces need translucent rendering without extra directional shading");
        }
        for (String face : new String[]{"up", "down", "north", "south", "east", "west"}) {
            int index = face.equals("up") ? 0 : face.equals("down") ? 2 : 1;
            var side = cube.getAsJsonObject("faces").getAsJsonObject(face);
            if (side.get("tintindex").getAsInt() != index || !face.equals(side.get("cullface").getAsString())) {
                throw new AssertionError("Cloud tint or culling changed on " + face);
            }
        }
        CloudTint[] variants = CloudTint.values();
        for (int y = -64; y < 320; y++) {
            for (int face = 0; face < 3; face++) {
                for (CloudTint tint : variants) {
                    int rgb = tint.color(y, face);
                    // Texture alpha is authoritative. The tint must not introduce a hard altitude band.
                    if ((rgb >>> 24) != 255 || channelGap(rgb, tint.color(y + 1, face)) > 1
                            || channelGap(rgb, tint.color(y, 0)) > 32) {
                        throw new AssertionError("Cloud shading discontinuity for " + tint + " at Y=" + y);
                    }
                    for (int i = 0; i < tint.ordinal(); i++) {
                        int gap = channelGap(rgb, variants[i].color(y, face));
                        if (gap == 0 || gap > 60) {
                            throw new AssertionError("Cloud palette contrast for " + variants[i] + " and " + tint);
                        }
                    }
                }
            }
        }
    }

    private static int channelGap(int a, int b) {
        int difference = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            difference = Math.max(difference, Math.abs(((a >> shift) & 255) - ((b >> shift) & 255)));
        }
        return difference;
    }

    private static JsonObject json(String path) {
        try (var input = CloudRenderingRegression.class.getResourceAsStream(path)) {
            if (input == null) throw new AssertionError("Missing resource " + path);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException ex) {
            throw new AssertionError("Cannot read " + path, ex);
        }
    }

    // In 1.19.2 BlendMode.apply only replaces lastApplied when the opaque flag changes.
    // An opaque sky followed by a custom light pass poisons the HUD vignette even after logout.
    private static void checkVignetteBlend() {
        BlendMode vanilla = new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL14.GL_FUNC_ADD);
        for (String shader : new String[]{"island_sky", "island_light", "island_thread"}) {
            String path = "/assets/gytrinket/shaders/core/" + shader + ".json";
            BlendMode mode = ShaderInstance.parseBlendNode(json(path).getAsJsonObject("blend"));
            if (mode.isOpaque() || ("island_sky".equals(shader) && !vanilla.equals(mode))) {
                throw new AssertionError(shader + " can override the HUD vignette blend after visiting the island");
            }
        }
    }
}
