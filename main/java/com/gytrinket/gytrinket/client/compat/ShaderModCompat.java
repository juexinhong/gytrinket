package com.gytrinket.gytrinket.client.compat;

import com.gytrinket.shared.client.ShaderBackend;
import net.minecraftforge.fml.ModList;

public final class ShaderModCompat {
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

    public static int getMaxDrawBuffers() {
        return isShadersEnabled() ? 4 : 8;
    }

    public static boolean shouldUseAlternateRendering() {
        return isShaderModLoaded() && isShadersEnabled();
    }
}
