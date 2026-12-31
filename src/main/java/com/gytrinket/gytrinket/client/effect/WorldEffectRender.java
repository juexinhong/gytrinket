package com.gytrinket.gytrinket.client.effect;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.energywave.EnergyWaveVisualManager;
import com.gytrinket.gytrinket.client.effect.reflectshield.ReflectShieldVisualManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.client.effect.dronebeam.DroneBeamVisualManager;
import com.gytrinket.gytrinket.client.explosion.SimulatedExplosionFXRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.gytrinket.gytrinket.core.entity.boss.glaucus.GlaucusVfxVolumetricRenderer;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.math.Matrix4f;
import net.minecraftforge.client.event.RenderLevelLastEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

/** 两阶段渲染共用相机状态，体积波和子弹光带使用相同的场景深度。 */
public final class WorldEffectRender {
    private static Frame deferred;

    private WorldEffectRender() {}

    public static void onRenderStage(RenderLevelStageEvent event) {
        var stage = event.getStage();

        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        if (ShaderModCompat.isRenderingShadows()) return;
        if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) deferred = null;

        boolean shaders = ShaderModCompat.isShaderPackInUse();
        if (stage != (shaders ? RenderLevelStageEvent.Stage.AFTER_PARTICLES
                : RenderLevelStageEvent.Stage.AFTER_WEATHER)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long time = mc.level.getGameTime();
        boolean energy = EnergyWaveVisualManager.hasWaves(time);
        boolean reflect = ReflectShieldVisualManager.hasWaves(time);
        GlaucusVfxVolumetricRenderer.registerProjectileTrails(mc);
        long now = System.nanoTime();
        boolean trails = DroneBulletTrailManager.advance(event.getPartialTick(), event.getFrustum(), now);
        boolean beam = DroneBeamVisualManager.hasBeams(time);
        boolean explosion = SimulatedExplosionFXRenderer.hasEffects(now);
        boolean glaucus = GlaucusVfxVolumetricRenderer.hasEffects(mc);
        if (!energy && !reflect && !trails && !beam && !explosion && !glaucus) return;

        Camera camera = event.getCamera();
        var left = camera.getLeftVector();
        var up = camera.getUpVector();
        // Forge 旧版的相机旋转在事件 PoseStack 中。
        Frame frame = new Frame(event.getProjectionMatrix().copy(), event.getPoseStack().last().pose().copy(),
                camera.getPosition(), new Vec3(-left.x(), -left.y(), -left.z()).normalize(),
                new Vec3(up.x(), up.y(), up.z()).normalize(), time, event.getPartialTick(),
                energy, reflect, trails, beam, explosion, glaucus, event.getFrustum(), now);
        if (shaders) deferred = frame;
        else render(frame, false);
    }

    public static void onRenderLevelLast(RenderLevelLastEvent event) {
        renderDeferred();
    }

    private static void renderDeferred() {
        Frame frame = deferred;
        deferred = null;
        if (frame != null && ShaderModCompat.isShaderPackInUse() && !ShaderModCompat.isRenderingShadows()) {
            render(frame, true);
        }
    }

    public static void clear() {
        deferred = null;
        DroneBeamVisualManager.clear();
        SimulatedExplosionFXRenderer.clear();
        GlaucusVfxVolumetricRenderer.clear();
        VolumetricDepthHelper.clear();
    }

    private static void render(Frame frame, boolean shaders) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.viewWidth <= 0 || main.viewHeight <= 0) return;
        boolean glaucusVisible = frame.glaucus()
                && GlaucusVfxVolumetricRenderer.prepareVisibleBatch(frame.frustum(), frame.camera(), frame.partialTick());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int write = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            var viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            var masks = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, masks);
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            int face = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
            int blendRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
            int blendAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
            int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            int destRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            int destAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            int texture0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);

            try {
                if (scissor) RenderSystem.disableScissor();
                int sceneDepth = resolveSceneDepth(frame, main, shaders, glaucusVisible);
                main.bindWrite(true);
                RenderSystem.colorMask(true, true, true, true);
                if (frame.energy()) EnergyWaveVisualManager.render(frame, main, sceneDepth);
                if (frame.reflect()) ReflectShieldVisualManager.render(frame, main, sceneDepth);
                if (frame.beam()) DroneBeamVisualManager.render(frame, main, sceneDepth);
                if (frame.explosion()) SimulatedExplosionFXRenderer.render(frame, main, sceneDepth);
                if (glaucusVisible) GlaucusVfxVolumetricRenderer.render(frame, main, sceneDepth);
                if (frame.trails()) DroneBulletTrailManager.render(frame, main, shaders ? sceneDepth : -1);
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, write);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
                RenderSystem.activeTexture(GL13.GL_TEXTURE0);
                RenderSystem.bindTexture(texture0);
                RenderSystem.activeTexture(activeTexture);
                RenderSystem.colorMask(masks.get(0) != 0, masks.get(1) != 0, masks.get(2) != 0, masks.get(3) != 0);
                RenderSystem.depthMask(depthWrite);
                if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                GL11.glCullFace(face);
                if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
                if (scissor) GlStateManager._enableScissorTest(); else RenderSystem.disableScissor();
                GL20.glBlendEquationSeparate(blendRgb, blendAlpha);
                GlStateManager._blendFuncSeparate(sourceRgb, destRgb, sourceAlpha, destAlpha);
                if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            }
        }
    }

    private static int resolveSceneDepth(Frame frame, RenderTarget main, boolean shaders, boolean glaucusVisible) {
        int sceneDepth = -1;
        if (shaders) {
            int mainDepth = main.getDepthTextureId();
            // 优先使用 Iris/Oculus 的独立 depthtex2（不含手持，与 1.21.1 对齐），避免与主 FBO 产生反馈循环
            int noHand = ShaderModCompat.getIrisNoHandDepthTexture();
            if (noHand > 0 && noHand != mainDepth) {
                sceneDepth = noHand;
            } else {
                int irisDepth = ShaderModCompat.getIrisDepthTexture();
                if (irisDepth > 0 && irisDepth != mainDepth) {
                    sceneDepth = irisDepth;
                }
            }
        }
        // 缩放视口下，单独绘制弹道时也不能在全屏坐标上直接做硬件深度测试。
        boolean scaledTrails = shaders && frame.trails() && ShaderModCompat.depthViewportScale() != 1.0F;
        if (sceneDepth <= 0 && (scaledTrails || frame.energy() || frame.reflect() || frame.beam() || frame.explosion() || glaucusVisible)) {
            sceneDepth = VolumetricDepthHelper.copySceneDepth(main, main);
        }
        return sceneDepth;
    }

    public static void setupShader(ShaderInstance shader, Frame frame, RenderTarget target, int depthTexture) {
        shader.MODEL_VIEW_MATRIX.set(frame.view());
        shader.PROJECTION_MATRIX.set(frame.projection());
        shader.safeGetUniform("ViewportSize").set((float) target.viewWidth, (float) target.viewHeight);
        ShaderModCompat.bindSceneDepth(shader, depthTexture);
    }

    public static void setupVolumeShader(ShaderInstance shader, Frame frame, RenderTarget target, int depthTexture) {
        setupShader(shader, frame, target, depthTexture);
        shader.safeGetUniform("InvModelViewMat").set(inverse(frame.view()));
        shader.safeGetUniform("InvProjMat").set(inverse(frame.projection()));
    }

    private static Matrix4f inverse(Matrix4f matrix) {
        Matrix4f result = matrix.copy();
        result.invert();
        return result;
    }

    public static void draw(ShaderInstance shader, BufferBuilder.RenderedBuffer geometry, boolean volume, boolean hardwareDepth) {
        try {
            shader.apply();
            // Forge 旧版 apply() 会套用 JSON 的 BlendMode。绑定之后再设置预乘混合。
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            if (hardwareDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            if (volume) {
                RenderSystem.enableCull();
                GL11.glCullFace(GL11.GL_FRONT);
            } else {
                RenderSystem.disableCull();
            }
            BufferUploader.draw(geometry);
        } finally {
            shader.clear();
        }
    }

    public record Frame(Matrix4f projection, Matrix4f view, Vec3 camera, Vec3 right, Vec3 up,
                        long time, float partialTick, boolean energy, boolean reflect, boolean trails, boolean beam, boolean explosion, boolean glaucus,
                        Frustum frustum, long nowNanos) {}
}
