package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;

/**
 * 只给区块半透明着色器添加一个针对凝云贴图的片元测试。保留原有纹理、光照、
 * 透明排序和颜色输出。光影包的水面程序由 Iris 转换后再接入，不改磁盘上的包。
 */
public final class CloudShader {
    private CloudShader() {}

    private static final Pattern ENTRY = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");
    // 仅识别从空云色、远平面深度开始的生成调用。保留光影的其他雾效、光照和输出。
    private static final Pattern VOLUME_CALL = Pattern.compile(
            "(?<=[;{}])\\s*(?:clouds\\s*=\\s*GetClouds\\s*\\(\\s*cloudLinearDepth\\s*,"
                    + "|computeVolumetricClouds\\s*\\(\\s*vc\\s*,\\s*atmosphereColor\\s*,"
                    + "|drawPlanarClouds\\s*\\(\\s*pc\\s*,\\s*atmosphereColor\\s*,)");
    private static final String FRAGMENT = readFilter();
    private static final String VERTEX = """
            uniform ivec3 gyCloudSize;
            uniform vec4 gyCloudUv[4];
            out vec4 gyCloudRay;
            void gyCloudVertex(vec3 relativePos, vec2 atlasUv) {
                if (gyCloudSize.x == 0) {
                    gyCloudRay = vec4(0.0);
                    return;
                }
                float useCloud = 0.0;
                for (int i = 0; i < 4; i++) {
                    vec4 rect = gyCloudUv[i];
                    if (all(greaterThanEqual(atlasUv, rect.xy)) && all(lessThanEqual(atlasUv, rect.zw)))
                        useCloud = 1.0;
                }
                gyCloudRay = vec4(relativePos, useCloud);
            }
            """;

    /**
     * Rethinking Voxels 的水面程序会按天空云深度丢弃地形，Solas 有相似的混合遮罩。
     * 在合成时保持无云的初始值，避免透明地形已经消失后才覆盖背景天空。
     */
    public static String guardSkyClouds(String source) {
        if (source == null || source.contains("gyIslandBlockClouds")
                || !(source.contains("cloudLinearDepth") || source.contains("cloudDepth"))) return source;
        Matcher main = ENTRY.matcher(source);
        if (!main.find()) return source;
        String body = source.substring(main.end());
        Matcher calls = VOLUME_CALL.matcher(body);
        if (!calls.find()) return source;
        return source.substring(0, main.start()) + "\nuniform bool gyIslandBlockClouds;\n"
                + main.group() + calls.replaceAll("\nif (!gyIslandBlockClouds) $0");
    }

    private static String readFilter() {
        try (var in = CloudShader.class.getResourceAsStream("/assets/gytrinket/shaders/include/cloud_visibility.glsl")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            LoggerFactory.getLogger(CloudShader.class).warn("Missing cloud visibility shader");
        } catch (IOException error) {
            LoggerFactory.getLogger(CloudShader.class).warn("Cannot load cloud visibility shader", error);
        }
        return "";
    }

    private static boolean hasTerrainAttributes(String vertex, boolean sodium) {
        if (!sodium) {
            return vertex.contains("Position") && vertex.contains("ChunkOffset") && vertex.contains("UV0");
        }
        return vertex.contains("_vert_position") && vertex.contains("_get_draw_translation")
                && vertex.contains("u_RegionOffset") && vertex.contains("_vert_tex_diffuse_coord")
                && vertex.contains("_draw_id");
    }

    public static boolean supported(String vertex, String fragment) {
        return hasTerrainAttributes(vertex, true)
                && ENTRY.matcher(vertex).find() && ENTRY.matcher(fragment).find()
                && !vertex.contains("gyCloudRay") && !fragment.contains("gyCloudRay") && !FRAGMENT.isEmpty();
    }

    private static final Pattern TRIANGLE_CONTROL = Pattern.compile(
            "\\blayout\\s*\\(\\s*vertices\\s*=\\s*3[Uu]?\\s*\\)\\s*out\\s*;");
    private static final Pattern TRIANGLE_EVALUATION = Pattern.compile(
            "\\blayout\\s*\\([^()]*\\btriangles\\b[^()]*\\)\\s*in\\s*;");

    /**
     * Iris 将顶点属性转换为 Sodium 的格式之后、编译各阶段之前，才同时确定完整接口。
     * 不直接依赖 Iris 的枚举，不修改 Iris 缓存中的源码，只改能成对传递光线的阶段。
     */
    public static <S extends Enum<?>> Map<S, String> extendTranslucentStages(Map<S, String> stages) {
        S vertex = null, control = null, evaluation = null, fragment = null;
        boolean unsupported = false;
        for (var stage : stages.entrySet()) {
            if (stage.getValue() == null) continue;
            switch (stage.getKey().name()) {
                case "VERTEX" -> vertex = stage.getKey();
                case "TESS_CONTROL" -> control = stage.getKey();
                case "TESS_EVAL" -> evaluation = stage.getKey();
                case "FRAGMENT" -> fragment = stage.getKey();
                default -> unsupported = true;
            }
        }
        ShaderModCompat.updateDepthViewport(vertex == null ? "" : stages.get(vertex));
        if (unsupported || vertex == null || fragment == null || (control == null) != (evaluation == null)
                || !supported(stages.get(vertex), stages.get(fragment))) return stages;
        var patched = new LinkedHashMap<>(stages);
        if (control != null) {
            String tc = tessellationStage(stages.get(control), true);
            String te = tessellationStage(stages.get(evaluation), false);
            if (tc == null || te == null) return stages;
            patched.put(control, tc);
            patched.put(evaluation, te);
        }
        patched.put(vertex, extend(stages.get(vertex), true, true));
        patched.put(fragment, extend(stages.get(fragment), false, true));
        return patched;
    }

    private static String tessellationStage(String source, boolean control) {
        // TCS 保持每个三角形的三个控制点，TES 通过重心坐标还原相机相对位置和云面标记。
        // 不支持几何着色器、四边形、自定义控制点数或已经扩展的接口。
        Pattern layout = control ? TRIANGLE_CONTROL : TRIANGLE_EVALUATION;
        Matcher entry = ENTRY.matcher(source);
        if (!layout.matcher(source).find() || !entry.find()
                || source.contains("gyCloudRay") || source.contains("gyCloudControlRay")) return null;
        String declarations = control
                ? "\nin vec4 gyCloudRay[];\nout vec4 gyCloudControlRay[];\n"
                : "\nin vec4 gyCloudControlRay[];\nout vec4 gyCloudRay;\n";
        String transfer = control
                ? "\n    gyCloudControlRay[gl_InvocationID] = gyCloudRay[gl_InvocationID];\n"
                : """

                      gyCloudRay = gyCloudControlRay[0] * gl_TessCoord.x
                                 + gyCloudControlRay[1] * gl_TessCoord.y
                                 + gyCloudControlRay[2] * gl_TessCoord.z;
                  """;
        // barrier() 必须留在 TCS 的 main 内，不能把原始入口改写成普通函数。
        return source.substring(0, entry.start()) + declarations + entry.group() + transfer + source.substring(entry.end());
    }

    public static String extend(String source, boolean vertex, boolean sodium) {
        if (FRAGMENT.isEmpty() || source.contains("gyCloudRay")) return source;
        Matcher entry = ENTRY.matcher(source);
        if (!entry.find()) return source;
        String original = source.substring(0, entry.start()) + "void gyCloudOriginalMain() {"
                + source.substring(entry.end());
        if (!vertex) return original + "\n" + FRAGMENT
                + "\nvoid main() { if (gyCloudHidden()) discard; gyCloudOriginalMain(); }\n";
        // 资源包可能单独替换原版顶点程序。保留与片元程序匹配的接口，
        // 但传入零标记，不去读取资源包未提供的地形属性。
        if (!hasTerrainAttributes(source, sodium)) {
            return original + "\nout vec4 gyCloudRay;\n"
                    + "void main() { gyCloudOriginalMain(); gyCloudRay = vec4(0.0); }\n";
        }
        String args = sodium ? "_vert_position + u_RegionOffset + _get_draw_translation(_draw_id), _vert_tex_diffuse_coord"
                : "Position + ChunkOffset, UV0";
        return original + "\n" + VERTEX
                + "\nvoid main() { gyCloudOriginalMain(); gyCloudVertex(" + args + "); }\n";
    }
}
