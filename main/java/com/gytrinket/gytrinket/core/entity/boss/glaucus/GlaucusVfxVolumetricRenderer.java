package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.VolumetricRenderGeometry;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 蓝龙（Glaucus）全套 3D 体积光效渲染器（对齐《新星漂移》Nova Drift 原版美术表现）：
 * <ul>
 *   <li>追踪漩涡（{@code oGlaucusMaelstrom}）：使用 {@code gytrinket_glaucus_maelstrom_vol} 体积光线步进着色器，
 *       还原 {@code sGlaucusMaelstrom + sRailBlastBlue} 的钴蓝/靛紫宽幅对数旋臂、深空暗环护城河、双层钴蓝约束环与电紫洋红奇点核；</li>
 *   <li>半追踪齐射飞镖（{@code oGlaucusProjectile}）：使用 {@code gytrinket_glaucus_projectile_vol}（Mode 0），
 *       还原 {@code sGlaucusProjectile} 的圆润紫粉白炽彗头、冰蓝包层、电青内矛与钴靛锥尾；</li>
 *   <li>蛇形火焰弹（{@code oGlaucusSpit}）：使用 {@code gytrinket_glaucus_projectile_vol}（Mode 1），
 *       还原 {@code sVenomStrikeBlue} 的薄荷青核、碧青/蔚蓝三维新月穹壳、电光蓝凹槽尾焰与 {@code hueCycle} 色相循环；</li>
 *   <li>蓄力能量球（{@code sGlaucusCharge}）：使用 {@code gytrinket_glaucus_projectile_vol}（Mode 2），
 *       驱动 Barrage 体节波次蓄力球与 Venom 喷吐时的口部亮光。</li>
 * </ul>
 * 完整支持 Vanilla 与 Iris 光影管线（{@code AFTER_PARTICLES} 保存矩阵 -> {@code AFTER_LEVEL} 采样 {@code SceneDepth} 像素级遮挡合成）。
 */
public final class GlaucusVfxVolumetricRenderer {

    private static final Vec3 AXIS_X = new Vec3(1.0, 0.0, 0.0);
    private static final Vec3 AXIS_Y = new Vec3(0.0, 1.0, 0.0);
    private static final Vec3 AXIS_Z = new Vec3(0.0, 0.0, 1.0);

    private static final float MAELSTROM_EXTENT_MULT = 1.52F;

    private static TextureTarget sceneColorCopyTarget = null;
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;
    private static Vec3 savedCamUp = AXIS_Y;
    private static float savedPartialTick = 0.0F;

    private GlaucusVfxVolumetricRenderer() {}

    public static void clear() {
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
        savedCamUp = AXIS_Y;
        savedPartialTick = 0.0F;
        TextureTarget old = sceneColorCopyTarget;
        sceneColorCopyTarget = null;
        if (old != null) {
            Runnable release = old::destroyBuffers;
            if (RenderSystem.isOnRenderThread()) {
                release.run();
            } else {
                RenderSystem.recordRenderCall(release::run);
            }
        }
    }

    public static void onRenderLevelLast(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (ShaderModCompat.isRenderingShadows()) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
                savedPartialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
                Vector3f up = event.getCamera().getUpVector();
                savedCamUp = new Vec3(up.x(), up.y(), up.z()).normalize();
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                renderIris(event, mc);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            renderVanilla(event, mc);
        }
    }

    private static void renderVanilla(RenderLevelStageEvent event, Minecraft mc) {
        ShaderInstance maelstromShader = ModShaders.getGlaucusMaelstromVolShader();
        ShaderInstance projectileShader = ModShaders.getGlaucusProjectileVolShader();
        if (maelstromShader == null && projectileShader == null) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        Vector3f upVec = camera.getUpVector();
        Vec3 camUp = new Vec3(upVec.x(), upVec.y(), upVec.z()).normalize();

        SceneBatch batch = collectVisible(mc, event.getFrustum(), camPos, partialTick);
        if (batch.isEmpty()) return;

        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepthTex = VolumetricDepthHelper.getSceneDepth(event, main);

        Matrix4f projMat = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f invProj = new Matrix4f(projMat).invert();
        Matrix4f vertexMatrix = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(vertexMatrix);
        Matrix4f viewProjMat = new Matrix4f(projMat).mul(combinedMV);
        Matrix4f invModelView = new Matrix4f(combinedMV).invert();

        beginVolumetricPass();
        try {
            if (maelstromShader != null && !batch.maelstroms.isEmpty()) {
                bindCommonUniforms(maelstromShader, main.width, main.height, sceneDepthTex, invProj, invModelView);
                if (maelstromShader.getUniform("ViewProjMat") != null) {
                    maelstromShader.getUniform("ViewProjMat").set(viewProjMat);
                }
                drawMaelstroms(maelstromShader, main, vertexMatrix, camPos, camUp, batch.maelstroms);
            }
            if (projectileShader != null && !batch.projectiles.isEmpty()) {
                bindCommonUniforms(projectileShader, main.width, main.height, sceneDepthTex, invProj, invModelView);
                drawProjectilesAndCharges(projectileShader, vertexMatrix, camPos, batch.projectiles);
            }
        } finally {
            endVolumetricPass();
        }
    }

    private static void renderIris(RenderLevelStageEvent event, Minecraft mc) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null || savedPoseStackMatrix == null) {
            return;
        }
        ShaderInstance maelstromShader = ModShaders.getGlaucusMaelstromVolShader();
        ShaderInstance projectileShader = ModShaders.getGlaucusProjectileVolShader();
        if (maelstromShader == null && projectileShader == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        SceneBatch batch = collectVisible(mc, event.getFrustum(), camPos, savedPartialTick);
        if (batch.isEmpty()) return;

        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) {
            irisDepth = ShaderModCompat.getIrisDepthTexture();
        }

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(savedProjectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            RenderSystem.applyModelViewMatrix();

            Matrix4f vertexMatrix = new Matrix4f(savedModelViewMatrix).mul(savedPoseStackMatrix);
            Matrix4f viewProjMat = new Matrix4f(savedProjectionMatrix).mul(vertexMatrix);
            Matrix4f invModelView = new Matrix4f(vertexMatrix).invert();
            Matrix4f invProj = new Matrix4f(savedProjectionMatrix).invert();

            beginVolumetricPass();
            if (maelstromShader != null && !batch.maelstroms.isEmpty()) {
                bindCommonUniforms(maelstromShader, main.width, main.height, irisDepth, invProj, invModelView);
                if (maelstromShader.getUniform("ViewProjMat") != null) {
                    maelstromShader.getUniform("ViewProjMat").set(viewProjMat);
                }
                drawMaelstroms(maelstromShader, main, vertexMatrix, camPos, savedCamUp, batch.maelstroms);
            }
            if (projectileShader != null && !batch.projectiles.isEmpty()) {
                bindCommonUniforms(projectileShader, main.width, main.height, irisDepth, invProj, invModelView);
                drawProjectilesAndCharges(projectileShader, vertexMatrix, camPos, batch.projectiles);
            }
        } finally {
            endVolumetricPass();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static SceneBatch collectVisible(Minecraft mc, Frustum frustum, Vec3 camPos, float partialTick) {
        List<MaelstromItem> maelstroms = new ArrayList<>();
        List<ProjectileOrChargeItem> projectiles = new ArrayList<>();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof GlaucusMaelstromEntity maelstrom) {
                float radius = maelstrom.getRenderRadius(partialTick);
                if (radius <= 0.03F) continue;
                Vec3 center = maelstrom.getRenderCenter(partialTick);
                float maxExtent = radius * MAELSTROM_EXTENT_MULT;
                AABB bounds = new AABB(center, center).inflate(maxExtent);
                if (!VolumetricRenderGeometry.isVisible(frustum, bounds)) continue;

                float ageTicks = maelstrom.tickCount + partialTick;
                float timeSec = ageTicks * 0.05F;
                float seed = ((maelstrom.getId() * 0.381966F) % 1.0F + 1.0F) % 1.0F;
                boolean released = maelstrom.isRenderReleased();
                if (!released) {
                    maelstrom.recordRenderedChargeCenter(center);
                }
                float releaseTransition = maelstrom.getReleaseTransition(partialTick);
                float chargeProgress = released
                        ? 1.0F
                        : Mth.clamp(radius / GlaucusMaelstromEntity.MAX_RADIUS, 0.02F, 1.0F);
                // 缓慢进动的三维世界自旋轴（倾角更明显，让绕漩涡走动时清晰感知立体空间赤道流与陀螺环）
                float prec = timeSec * 0.46F + seed * Mth.TWO_PI;
                Vec3 spinAxis = new Vec3(Mth.cos(prec) * 0.54F, 0.84F, Mth.sin(prec) * 0.54F).normalize();

                maelstroms.add(new MaelstromItem(
                        center, bounds, spinAxis, radius, maxExtent, timeSec, chargeProgress, releaseTransition, seed
                ));
            } else if (entity instanceof GlaucusProjectileEntity proj) {
                float renderScale = proj.getRenderScale(partialTick);
                if (renderScale <= 0.015F) continue;

                // 弹体与拖尾共用同一套客户端位置插值。
                Vec3 center = proj.getPosition(partialTick);
                Vec3 vel = proj.getRenderVelocity(partialTick);
                float speed = (float) vel.length();
                Vec3 forward = speed > 1.0E-4F ? vel.scale(1.0D / speed) : proj.getForward();
                if (forward.lengthSqr() < 1.0E-5D) forward = AXIS_Z;

                float ageTicks = proj.tickCount + partialTick;
                float timeSec = ageTicks * 0.05F;
                float seed = ((proj.getId() * 0.271828F) % 1.0F + 1.0F) % 1.0F;

                float stretch = 1.0F + Mth.clamp((speed - 0.30F) * 1.35F, 0.0F, 1.30F);
                float radius = 0.24F * renderScale;
                float frontLen = 0.38F * stretch * renderScale;
                float backLen = 1.12F * stretch * renderScale;
                float span = radius * 2.15F;
                float back = backLen + radius * 0.65F;
                float front = frontLen + radius * 1.15F;

                VolumetricBox box = VolumetricBox.along(center, forward, span, back, front);
                if (!VolumetricBox.isVisible(frustum, box.bounds())) continue;

                projectiles.add(new ProjectileOrChargeItem(
                        box, 0.0F, radius, frontLen, backLen, timeSec, 1.0F, 0.0F, seed
                ));
            } else if (entity instanceof GlaucusVenomSpitEntity spit) {
                float renderScale = spit.getRenderScale(partialTick);
                if (renderScale <= 0.015F) continue;

                Vec3 center = spit.getPosition(partialTick);
                Vec3 vel = spit.getRenderVelocity(partialTick);
                float speed = (float) vel.length();
                Vec3 forward = speed > 1.0E-4F ? vel.scale(1.0D / speed) : spit.getForward();
                if (forward.lengthSqr() < 1.0E-5D) forward = AXIS_Z;

                float ageTicks = spit.tickCount + partialTick;
                float timeSec = ageTicks * 0.05F;
                float seed = ((spit.getId() * 0.271828F) % 1.0F + 1.0F) % 1.0F;
                float pulse = 1.0F + Mth.sin(ageTicks * 0.52F + spit.getId()) * 0.055F;
                float radius = 0.42F * renderScale * pulse;
                float frontLen = radius * 1.12F;
                float backLen = radius * 1.85F;
                float span = radius * 1.55F;
                float back = backLen * 1.15F;
                float front = frontLen * 1.35F;
                float alpha = Mth.clamp(renderScale * 1.55F, 0.18F, 1.0F);
                float huePhase = ((spit.getId() * 0.173205F) % 1.0F + 1.0F) % 1.0F;

                VolumetricBox box = VolumetricBox.along(center, forward, span, back, front);
                if (!VolumetricBox.isVisible(frustum, box.bounds())) continue;

                projectiles.add(new ProjectileOrChargeItem(
                        box, 1.0F, radius, frontLen, backLen, timeSec, alpha, huePhase, seed
                ));
            } else if (entity instanceof GlaucusBossEntity boss) {
                collectBossChargeOrbs(boss, frustum, partialTick, projectiles);
            }
        }

        if (maelstroms.size() > 1) {
            maelstroms.sort(Comparator.comparingDouble((MaelstromItem m) -> m.center.distanceToSqr(camPos)).reversed());
        }
        if (projectiles.size() > 1) {
            projectiles.sort(Comparator.comparingDouble((ProjectileOrChargeItem p) -> p.box.origin().distanceToSqr(camPos)).reversed());
        }
        return new SceneBatch(maelstroms, projectiles);
    }

    /** 收集体节蓄力球和蛇形火焰弹的喷口亮光。 */
    private static void collectBossChargeOrbs(GlaucusBossEntity boss, Frustum frustum, float partialTick,
                                              List<ProjectileOrChargeItem> out) {
        if (!boss.isChainInitialized() || !boss.isAlive()) {
            return;
        }
        int phase = boss.getPhase();
        float ageTicks = boss.tickCount + partialTick;
        float timeSec = ageTicks * 0.05F;
        if (phase == GlaucusBossEntity.PHASE_VENOM) {
            float orbIntensity = boss.getVenomMouthOrbIntensity(partialTick);
            if (orbIntensity > 0.02F) {
                float radius = (0.14F + 0.88F * orbIntensity) * GlaucusKinematics.WORLD_SCALE;
                // 从原版 sGlaucusCharge 紫蓝平滑过渡至喷吐瞬间的碧青电浆色，并在喷吐结束后平滑缩灭
                float aquaShift = Mth.clamp((orbIntensity - 0.25F) / 0.75F, 0.0F, 1.0F);
                float alpha = Mth.clamp(orbIntensity * 1.05F, 0.0F, 1.0F);
                addChargeOrb(out, frustum, boss.getMouthRenderPos(partialTick), radius, timeSec, alpha, aquaShift, 0.13F);
            }
        } else if (phase == GlaucusBossEntity.PHASE_BARRAGE) {
            // 还原原版 Barrage 沿全部 28 节体节向尾推进的 sGlaucusCharge 两侧齐射蓄力球波浪
            GlaucusKinematics.NodePose[] segments = boss.getSegments();
            for (int i = 0; i < GlaucusKinematics.SEGMENT_COUNT; i++) {
                float segCharge = boss.getSegmentChargeGlow(i, partialTick);
                if (segCharge <= 0.08F) continue;

                GlaucusKinematics.NodePose seg = segments[i];
                Vec3 segPos = seg.lerpPos(partialTick);
                float segYawRad = seg.lerpYaw(partialTick) * Mth.DEG_TO_RAD;
                float rel = GlaucusKinematics.segmentRelScale(i);
                double lateral = Math.max(0.42D, 0.86D * GlaucusKinematics.WORLD_SCALE * rel);
                double rightX = Math.cos(segYawRad);
                double rightZ = Math.sin(segYawRad);

                float orbRadius = (0.17F + 0.36F * segCharge) * GlaucusKinematics.WORLD_SCALE * (0.48F + 0.52F * rel);
                float alpha = Mth.clamp(segCharge * 1.08F, 0.0F, 1.0F);
                float segSeed = (i * 0.0713F) % 1.0F;

                addChargeOrb(out, frustum,
                        new Vec3(segPos.x + rightX * lateral, segPos.y, segPos.z + rightZ * lateral),
                        orbRadius, timeSec, alpha, 0.0F, segSeed);
                addChargeOrb(out, frustum,
                        new Vec3(segPos.x - rightX * lateral, segPos.y, segPos.z - rightZ * lateral),
                        orbRadius, timeSec, alpha, 0.0F, (segSeed + 0.5F) % 1.0F);
            }
        }
    }

    private static void addChargeOrb(List<ProjectileOrChargeItem> out, Frustum frustum,
                                     Vec3 center, float radius, float timeSec,
                                     float alpha, float hueShift, float seed) {
        if (radius <= 0.02F || alpha <= 0.02F) return;
        float extent = radius * 1.32F;
        AABB bounds = new AABB(center, center).inflate(extent);
        if (!VolumetricRenderGeometry.isVisible(frustum, bounds)) return;
        VolumetricBox box = new VolumetricBox(center, AXIS_Z, AXIS_X, AXIS_Y, extent, extent, extent, bounds);
        out.add(new ProjectileOrChargeItem(box, 2.0F, radius, extent, extent, timeSec, alpha, hueShift, seed));
    }

    private static int captureSceneColor(RenderTarget main) {
        if (main == null || main.width <= 0 || main.height <= 0) {
            return -1;
        }
        int w = main.width;
        int h = main.height;
        if (sceneColorCopyTarget == null || sceneColorCopyTarget.width != w || sceneColorCopyTarget.height != h) {
            if (sceneColorCopyTarget != null) {
                sceneColorCopyTarget.destroyBuffers();
            }
            sceneColorCopyTarget = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            sceneColorCopyTarget.setFilterMode(GL11.GL_LINEAR);
            RenderSystem.bindTexture(sceneColorCopyTarget.getColorTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        }
        main.bindWrite(false);
        int texId = sceneColorCopyTarget.getColorTextureId();
        RenderSystem.bindTexture(texId);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
        return texId;
    }

    private static void drawMaelstroms(ShaderInstance shader, RenderTarget main, Matrix4f vertexMatrix,
                                       Vec3 camPos, Vec3 camUp, List<MaelstromItem> items) {
        setUniformSafe(shader, "CamUp", (float) camUp.x, (float) camUp.y, (float) camUp.z);
        for (MaelstromItem item : items) {
            int sceneColorTex = captureSceneColor(main);
            if (sceneColorTex > 0) {
                shader.setSampler("SceneColor", sceneColorTex);
                setUniformSafe(shader, "UseSceneColor", 1.0F);
            } else {
                setUniformSafe(shader, "UseSceneColor", 0.0F);
            }
            Vec3 relCenter = item.center.subtract(camPos);
            setUniformSafe(shader, "MaelstromCenter", (float) relCenter.x, (float) relCenter.y, (float) relCenter.z);
            setUniformSafe(shader, "SpinAxis", (float) item.spinAxis.x, (float) item.spinAxis.y, (float) item.spinAxis.z);
            setUniformSafe(shader, "MaxExtent", item.maxExtent);
            setUniformSafe(shader, "VortexRadius", item.radius);
            setUniformSafe(shader, "Time", item.timeSec);
            setUniformSafe(shader, "ChargeProgress", item.chargeProgress);
            setUniformSafe(shader, "IsReleased", item.isReleased);
            setUniformSafe(shader, "Seed", item.seed);
            setUniformSafe(shader, "DetailScale", VolumetricRenderGeometry.detailScale(item.bounds, camPos));

            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            VolumetricRenderGeometry.emitRightHandedBox(
                    vertexMatrix, buffer, relCenter, AXIS_X, AXIS_Y, AXIS_Z,
                    item.maxExtent, item.maxExtent, item.maxExtent);

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static void drawProjectilesAndCharges(ShaderInstance shader, Matrix4f vertexMatrix, Vec3 camPos,
                                                  List<ProjectileOrChargeItem> items) {
        for (ProjectileOrChargeItem item : items) {
            VolumetricBox box = item.box;
            Vec3 relCenter = box.origin().subtract(camPos);
            Vec3 right = box.right();
            Vec3 up = box.up();
            Vec3 forward = box.forward();

            setUniformSafe(shader, "RightAxis", (float) right.x, (float) right.y, (float) right.z);
            setUniformSafe(shader, "UpAxis", (float) up.x, (float) up.y, (float) up.z);
            setUniformSafe(shader, "ForwardAxis", (float) forward.x, (float) forward.y, (float) forward.z);
            setUniformSafe(shader, "EffectCenter", (float) relCenter.x, (float) relCenter.y, (float) relCenter.z);
            setUniformSafe(shader, "MaxSpan", box.span());
            setUniformSafe(shader, "MaxBack", box.back());
            setUniformSafe(shader, "MaxForward", box.front());
            setUniformSafe(shader, "Kind", item.kind);
            setUniformSafe(shader, "Radius", item.radius);
            setUniformSafe(shader, "FrontLen", item.frontLen);
            setUniformSafe(shader, "BackLen", item.backLen);
            setUniformSafe(shader, "Time", item.timeSec);
            setUniformSafe(shader, "Alpha", item.alpha);
            setUniformSafe(shader, "HuePhase", item.huePhase);
            setUniformSafe(shader, "Seed", item.seed);
            setUniformSafe(shader, "DetailScale", VolumetricRenderGeometry.detailScale(box.bounds(), camPos));

            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            VolumetricRenderGeometry.emitRightHandedBox(
                    vertexMatrix, buffer, relCenter, right, up, forward,
                    box.span(), box.back(), box.front());

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static void beginVolumetricPass() {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        GL11.glCullFace(GL11.GL_FRONT);
    }

    private static void endVolumetricPass() {
        GL11.glCullFace(GL11.GL_BACK);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void bindCommonUniforms(ShaderInstance shader, int width, int height, int depthTexId,
                                           Matrix4f invProj, Matrix4f invModelView) {
        if (shader.getUniform("InvModelViewMat") != null) {
            shader.getUniform("InvModelViewMat").set(invModelView);
        }
        if (shader.getUniform("InvProjMat") != null) {
            shader.getUniform("InvProjMat").set(invProj);
        }
        setUniformSafe(shader, "ViewportSize", (float) Math.max(width, 1), (float) Math.max(height, 1));
        if (depthTexId > 0) {
            shader.setSampler("SceneDepth", depthTexId);
            setUniformSafe(shader, "UseSceneDepth", 1.0F);
        } else {
            setUniformSafe(shader, "UseSceneDepth", 0.0F);
        }
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1, float v2) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1, v2);
    }

    private record MaelstromItem(Vec3 center, AABB bounds, Vec3 spinAxis, float radius, float maxExtent,
                                 float timeSec, float chargeProgress, float isReleased, float seed) {}

    private record ProjectileOrChargeItem(VolumetricBox box, float kind, float radius, float frontLen, float backLen,
                                          float timeSec, float alpha, float huePhase, float seed) {}

    private record SceneBatch(List<MaelstromItem> maelstroms, List<ProjectileOrChargeItem> projectiles) {
        boolean isEmpty() {
            return maelstroms.isEmpty() && projectiles.isEmpty();
        }
    }
}
