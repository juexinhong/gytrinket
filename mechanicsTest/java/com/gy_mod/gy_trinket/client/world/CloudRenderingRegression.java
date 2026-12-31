package com.gy_mod.gy_trinket.client.world;

import com.gy_mod.gy_trinket.client.compat.ShaderModCompat;

/** No GL context or external shader pack is required to check the source transformations. */
public final class CloudRenderingRegression {
    private CloudRenderingRegression() {}

    public static void run() {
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
}
