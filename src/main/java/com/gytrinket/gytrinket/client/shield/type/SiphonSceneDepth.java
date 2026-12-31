package com.gytrinket.gytrinket.client.shield.type;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;

/** Preserves the world depth while the ribbon bodies occlude their own fine detail. */
final class SiphonSceneDepth {
    private static TextureTarget snapshot;

    private SiphonSceneDepth() {}

    static boolean capture(RenderTarget scene) {
        if (scene.getDepthTextureId() < 0) return false;
        try {
            if (snapshot == null || snapshot.width != scene.width || snapshot.height != scene.height
                    || snapshot.isStencilEnabled() != scene.isStencilEnabled()) {
                if (snapshot != null) snapshot.destroyBuffers();
                snapshot = new TextureTarget(scene.width, scene.height, true, Minecraft.ON_OSX);
                if (scene.isStencilEnabled()) snapshot.enableStencil();
            }
            snapshot.copyDepthFrom(scene);
        } finally {
            scene.bindWrite(false);
        }
        return true;
    }

    static void restore(RenderTarget scene) {
        scene.copyDepthFrom(snapshot);
        scene.bindWrite(false);
    }

    static void release() {
        TextureTarget target = snapshot;
        snapshot = null;
        if (target == null) return;
        if (RenderSystem.isOnRenderThread()) target.destroyBuffers();
        else RenderSystem.recordRenderCall(target::destroyBuffers);
    }
}
