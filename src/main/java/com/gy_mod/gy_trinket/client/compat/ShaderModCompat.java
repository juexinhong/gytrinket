package com.gy_mod.gy_trinket.client.compat;

import com.gytrinket.shared.client.ShaderBackend;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.regex.Pattern;

public final class ShaderModCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShaderModCompat.class);
    // Soft Voxels Lite 等在顶点阶段缩放几何，实际深度视口小于底层纹理。
    // 从已展开选项的坐标变换中读取比例，不猜测包名、版本或固定缩放。
    private static final Pattern DOWNSCALE = Pattern.compile(
            "\\bViewProjectionDownscaling\\s*\\([^)]*\\)\\s*\\{\\s*return\\s+\\w+\\s*\\*\\s*(0?\\.\\d+|1(?:\\.0+)?)\\s*[fF]?\\s*-");
    private static float depthViewportScale = 1.0F;

    public static void updateDepthViewport(String vertex) {
        var match = DOWNSCALE.matcher(vertex);
        depthViewportScale = match.find() ? Float.parseFloat(match.group(1)) : 1.0F;
        if (depthViewportScale < 0.1F || depthViewportScale > 1.0F) depthViewportScale = 1.0F;
    }

    public static float depthViewportScale() {
        return depthViewportScale;
    }

    /** 只缩放深度纹理的采样坐标。体积特效反投影和场景颜色仍使用完整屏幕坐标。 */
    public static void bindSceneDepth(ShaderInstance shader, int texture) {
        shader.setSampler("SceneDepth", Math.max(0, texture));
        shader.safeGetUniform("UseSceneDepth").set(texture > 0 ? 1.0F : 0.0F);
        if (texture > 0) {
            float scale = isShaderPackInUse() ? depthViewportScale() : 1.0F;
            shader.safeGetUniform("DepthScale").set(scale, scale);
        }
    }

    private ShaderModCompat() {}

    private static final class Backend {
        static final ShaderBackend VALUE = ShaderBackend.connect(
                ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus"),
                ShaderModCompat.class.getClassLoader());
    }

    public static void init() {
        isShaderModLoaded();
    }

    public static boolean isShaderModLoaded() {
        return isIrisLoaded() || isOptifineLoaded();
    }

    public static boolean isIrisLoaded() {
        return Backend.VALUE.isIrisLoaded();
    }

    public static boolean isOptifineLoaded() {
        return Backend.VALUE.isOptifineLoaded();
    }

    public static boolean isShaderPackInUse() {
        return Backend.VALUE.isShaderPackInUse();
    }

    public static boolean isShadersEnabled() {
        return Backend.VALUE.isShadersEnabled();
    }

    public static boolean isRenderingShadows() {
        return Backend.VALUE.isRenderingShadows();
    }

    public static int getIrisDepthTexture() {
        return Backend.VALUE.depthTexture(ShaderBackend.Depth.SCENE);
    }

    public static int getIrisNoHandDepthTexture() {
        return Backend.VALUE.depthTexture(ShaderBackend.Depth.NO_HAND);
    }

    public static int getIrisDepthTextureNoTranslucents() {
        return Backend.VALUE.depthTexture(ShaderBackend.Depth.NO_TRANSLUCENTS);
    }

    public static int[] getIrisRenderTargetSize() {
        return Backend.VALUE.renderTargetSize();
    }

    public static int[] getIrisCachedSize() {
        return Backend.VALUE.cachedTargetSize();
    }

    public static void reloadIrisPipeline() {
        if (Backend.VALUE.destroyPipeline()) {
            LOGGER.info("[shader] Iris pipeline destroyed for resize recovery");
        }
    }

    public static int getMaxDrawBuffers() {
        return isShadersEnabled() ? 4 : 8;
    }

    public static boolean shouldUseAlternateRendering() {
        return isShaderModLoaded() && isShadersEnabled();
    }
}
