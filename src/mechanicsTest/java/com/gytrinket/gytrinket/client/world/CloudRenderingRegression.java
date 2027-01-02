package com.gytrinket.gytrinket.client.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.gytrinket.gytrinket.client.GoldenLeavesColor.CloudTint;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** No GL context or external shader pack is required to check the source transformations. */
public final class CloudRenderingRegression {
    private CloudRenderingRegression() {}

    public static void run() {
        checkTessellation();
        checkCloudTints();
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

    private enum Stage { VERTEX, TESS_CONTROL, TESS_EVAL, GEOMETRY, FRAGMENT }

    private static void checkTessellation() {
        String vertex = """
                #version 430
                vec3 _vert_position, u_RegionOffset; vec2 _vert_tex_diffuse_coord; uint _draw_id;
                vec3 _get_draw_translation(uint id) { return vec3(0.0); }
                void main() { gl_Position = vec4(_vert_position, 1.0); }
                """;
        String fragment = "#version 430\nout vec4 colour; void main() { colour = vec4(1.0); }";
        String tc = "#version 430\nlayout (vertices=3) out; void main(void) { barrier(); }";
        String te = "#version 430\nlayout (triangles, fractional_odd_spacing, ccw) in; void main() {}";
        var pair = Map.of(Stage.VERTEX, vertex, Stage.FRAGMENT, fragment);
        var direct = CloudShader.extendTranslucentStages(pair);
        if (!direct.get(Stage.VERTEX).equals(CloudShader.extend(vertex, true, true))
                || !direct.get(Stage.FRAGMENT).equals(CloudShader.extend(fragment, false, true))) {
            throw new AssertionError("Direct Sodium terrain program changed");
        }
        var stages = Map.of(Stage.VERTEX, vertex, Stage.FRAGMENT, fragment, Stage.TESS_CONTROL, tc, Stage.TESS_EVAL, te);
        var linked = CloudShader.extendTranslucentStages(stages);
        String control = linked.get(Stage.TESS_CONTROL);
        String evaluation = linked.get(Stage.TESS_EVAL);
        if (!linked.get(Stage.VERTEX).equals(direct.get(Stage.VERTEX))
                || !linked.get(Stage.FRAGMENT).equals(direct.get(Stage.FRAGMENT))
                || !control.contains("in vec4 gyCloudRay[];") || !control.contains("out vec4 gyCloudControlRay[];")
                || !control.contains("gyCloudControlRay[gl_InvocationID] = gyCloudRay[gl_InvocationID];")
                || control.contains("gyCloudOriginalMain") || !control.contains("barrier();")
                || !evaluation.contains("in vec4 gyCloudControlRay[];") || !evaluation.contains("out vec4 gyCloudRay;")
                || !evaluation.contains("gyCloudControlRay[0] * gl_TessCoord.x")
                || !evaluation.contains("gyCloudControlRay[1] * gl_TessCoord.y")
                || !evaluation.contains("gyCloudControlRay[2] * gl_TessCoord.z")
                || CloudShader.extendTranslucentStages(linked) != linked) {
            throw new AssertionError("Cloud ray must cross triangular tessellation only once");
        }
        for (var stage : List.of(
                Map.of(Stage.TESS_CONTROL, tc), Map.of(Stage.TESS_EVAL, te),
                Map.of(Stage.TESS_CONTROL, tc, Stage.TESS_EVAL, te, Stage.GEOMETRY, "void main(){}"),
                Map.of(Stage.TESS_CONTROL, tc.replace("=3", "=4"), Stage.TESS_EVAL, te),
                Map.of(Stage.TESS_CONTROL, tc, Stage.TESS_EVAL, te.replace("triangles", "quads")),
                Map.of(Stage.TESS_CONTROL, tc, Stage.TESS_EVAL, te.replace("main", "other")))) {
            var unsupported = new EnumMap<>(pair);
            unsupported.putAll(stage);
            var before = Map.copyOf(unsupported);
            if (CloudShader.extendTranslucentStages(unsupported) != unsupported || !unsupported.equals(before)) {
                throw new AssertionError("Incompatible terrain stages must remain unmodified");
            }
        }
    }
}
