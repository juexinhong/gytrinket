package com.gytrinket.gytrinket.core.entity.boss.glaucus;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricBox;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.effect.VolumetricRenderGeometry;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.DroneBulletTrailManager;
import com.gytrinket.gytrinket.core.entity.construct.drone.client.renderer.TrailType;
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
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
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
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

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
    // 本体光晕需要复制整屏颜色并逐像素步进整条龙。保留原效果供对照，默认只绘制技能体积特效。
    public static final boolean ENABLE_BOSS_AURA_VOLUMETRIC = false;
    private static final float BOSS_AURA_RADIUS = 6.2F;
    private static final int[] AURA_SPINE_SEGMENTS = {
            -1, GlaucusKinematics.FORE_FIN_SEGMENT, 5, GlaucusKinematics.HIND_FIN_SEGMENT,
            12, 16, 21, 26
    };

    private static TextureTarget sceneColorCopyTarget = null;
    private static TextureTarget maelstromVolumeTarget;
    private static final float[] TRANSPARENT_BLACK = {0, 0, 0, 0};
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Matrix4f savedPoseStackMatrix = null;
    private static Vec3 savedCamUp = AXIS_Y;
    private static float savedPartialTick = 0.0F;

    private static ClientLevel trackedLevel;
    private static final Int2ObjectLinkedOpenHashMap<Entity> candidates = new Int2ObjectLinkedOpenHashMap<>();
    private static final IntOpenHashSet changedIds = new IntOpenHashSet();
    private static SceneBatch fabulousBatch;

    private GlaucusVfxVolumetricRenderer() {}

    private static boolean isCandidate(Entity entity) {
        return entity instanceof GlaucusBossEntity || entity instanceof GlaucusMaelstromEntity
                || entity instanceof GlaucusProjectileEntity || entity instanceof GlaucusVenomSpitEntity;
    }

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() == trackedLevel && isCandidate(event.getEntity())) changedIds.add(event.getEntity().getId());
    }

    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() == trackedLevel && isCandidate(event.getEntity())) changedIds.add(event.getEntity().getId());
    }

    // 加入事件早于正式插入，渲染时按 ID 确认，兼容事件取消和同 ID 替换。
    private static void refreshCandidates(ClientLevel level) {
        if (level != trackedLevel) {
            trackedLevel = level;
            candidates.clear();
            changedIds.clear();
            fabulousBatch = null;
            for (Entity entity : level.entitiesForRendering()) {
                if (isCandidate(entity)) candidates.put(entity.getId(), entity);
            }
        } else if (!changedIds.isEmpty()) {
            for (var ids = changedIds.iterator(); ids.hasNext();) {
                int id = ids.nextInt();
                Entity entity = level.getEntity(id);
                if (isCandidate(entity)) candidates.put(id, entity);
                else candidates.remove(id);
            }
            changedIds.clear();
        }
    }

    public static void clear() {
        trackedLevel = null;
        candidates.clear();
        changedIds.clear();
        fabulousBatch = null;
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedPoseStackMatrix = null;
        savedCamUp = AXIS_Y;
        savedPartialTick = 0.0F;
        releaseTarget(sceneColorCopyTarget);
        releaseTarget(maelstromVolumeTarget);
        sceneColorCopyTarget = null;
        maelstromVolumeTarget = null;
    }

    private static void releaseTarget(TextureTarget old) {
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
        if (stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        refreshCandidates(mc.level);
        if (candidates.isEmpty() || ShaderModCompat.isRenderingShadows()) return;

        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            // Sodium 在关闭光影时不会触发 Iris 阴影通道的实体剔除豁免，空中弹射物可能被区块可见性剔除而跳过
            // EntityRenderer.render，导致拖尾漏注册。此处直接按客户端活跃实体兜底注册流弹与蛇形火焰弹拖尾。
            registerProjectileTrails();
            return;
        }

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        boolean fabulous = !shaderActive && mc.levelRenderer.getCloudsTarget() != null;
        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
                savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
                savedPoseStackMatrix = new Matrix4f(event.getPoseStack().last().pose());
                savedPartialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
                Vector3f up = event.getCamera().getUpVector();
                savedCamUp = new Vec3(up.x(), up.y(), up.z()).normalize();
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                renderIris(mc, event.getCamera().getPosition(), event.getFrustum());
            }
        } else if (fabulous) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
                // 极佳画质的 transparencyChain.process() 末尾 blit 会清空主缓冲深度；
                // 必须在 AFTER_WEATHER（合成前）先复制完整主场景深度，供 AFTER_LEVEL 采样裁剪。
                fabulousBatch = visibleBatch(event);
                if (!fabulousBatch.isEmpty()) VolumetricDepthHelper.getSceneDepth(event, mc.getMainRenderTarget());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                SceneBatch batch = fabulousBatch;
                fabulousBatch = null;
                if (batch != null && !batch.isEmpty()) renderFabulous(event, mc, batch);
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            SceneBatch batch = visibleBatch(event);
            if (!batch.isEmpty()) renderVanilla(event, mc, batch,
                    VolumetricDepthHelper.getSceneDepth(event, mc.getMainRenderTarget()));
        }
    }

    private static void registerProjectileTrails() {
        for (Entity entity : candidates.values()) {
            if (entity instanceof GlaucusProjectileEntity proj) {
                DroneBulletTrailManager.registerTrail(proj, TrailType.GLAUCUS_BARRAGE_DART);
            } else if (entity instanceof GlaucusVenomSpitEntity spit) {
                DroneBulletTrailManager.registerTrail(spit, TrailType.GLAUCUS_VENOM_SPIT,
                        GlaucusVenomSpitRenderer.VENOM_SCALE);
            }
        }
    }

    private static SceneBatch visibleBatch(RenderLevelStageEvent event) {
        return collectVisible(event.getFrustum(), event.getCamera().getPosition(),
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    private static void renderVanilla(RenderLevelStageEvent event, Minecraft mc, SceneBatch batch, int sceneDepthTex) {
        ShaderInstance auraShader = ENABLE_BOSS_AURA_VOLUMETRIC ? ModShaders.getGlaucusAuraVolShader() : null;
        ShaderInstance maelstromShader = ModShaders.getGlaucusMaelstromVolShader();
        ShaderInstance projectileShader = ModShaders.getGlaucusProjectileVolShader();
        if (auraShader == null && maelstromShader == null && projectileShader == null) return;

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        Vector3f upVec = camera.getUpVector();
        Vec3 camUp = new Vec3(upVec.x(), upVec.y(), upVec.z()).normalize();

        RenderTarget main = mc.getMainRenderTarget();

        Matrix4f projMat = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f invProj = new Matrix4f(projMat).invert();
        Matrix4f vertexMatrix = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f combinedMV = new Matrix4f(RenderSystem.getModelViewStack()).mul(vertexMatrix);
        Matrix4f viewProjMat = new Matrix4f(projMat).mul(combinedMV);
        Matrix4f invModelView = new Matrix4f(combinedMV).invert();

        beginVolumetricPass();
        try {
            if (auraShader != null && !batch.bossAuras.isEmpty()) {
                bindCommonUniforms(auraShader, main.width, main.height, sceneDepthTex, invProj, invModelView);
                drawBossAuras(auraShader, main, vertexMatrix, camPos, batch.bossAuras);
            }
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

    private static void renderFabulous(RenderLevelStageEvent event, Minecraft mc, SceneBatch batch) {
        RenderTarget main = mc.getMainRenderTarget();
        int sceneDepthTex = VolumetricDepthHelper.getCapturedDepthTexture(main);
        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            renderVanilla(event, mc, batch, sceneDepthTex);
        } finally {
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(prevProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void renderIris(Minecraft mc, Vec3 camPos, Frustum frustum) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null || savedPoseStackMatrix == null) {
            return;
        }
        ShaderInstance auraShader = ENABLE_BOSS_AURA_VOLUMETRIC ? ModShaders.getGlaucusAuraVolShader() : null;
        ShaderInstance maelstromShader = ModShaders.getGlaucusMaelstromVolShader();
        ShaderInstance projectileShader = ModShaders.getGlaucusProjectileVolShader();
        if (auraShader == null && maelstromShader == null && projectileShader == null) return;

        SceneBatch batch = collectVisible(frustum, camPos, savedPartialTick);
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
            if (auraShader != null && !batch.bossAuras.isEmpty()) {
                bindCommonUniforms(auraShader, main.width, main.height, irisDepth, invProj, invModelView);
                drawBossAuras(auraShader, main, vertexMatrix, camPos, batch.bossAuras);
            }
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

    private static SceneBatch collectVisible(Frustum frustum, Vec3 camPos, float partialTick) {
        List<BossAuraItem> bossAuras = ENABLE_BOSS_AURA_VOLUMETRIC ? new ArrayList<>() : List.of();
        List<MaelstromItem> maelstroms = new ArrayList<>();
        List<ProjectileOrChargeItem> projectiles = new ArrayList<>();

        for (Entity entity : candidates.values()) {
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
                if (ENABLE_BOSS_AURA_VOLUMETRIC) {
                    collectBossAura(boss, frustum, partialTick, bossAuras);
                }
                collectBossChargeOrbs(boss, frustum, partialTick, projectiles);
            }
        }

        if (maelstroms.size() > 1) {
            maelstroms.sort(Comparator.comparingDouble((MaelstromItem m) -> m.center.distanceToSqr(camPos)).reversed());
        }
        if (projectiles.size() > 1) {
            projectiles.sort(Comparator.comparingDouble((ProjectileOrChargeItem p) -> p.box.origin().distanceToSqr(camPos)).reversed());
        }
        return new SceneBatch(bossAuras, maelstroms, projectiles);
    }

    /** 收集蓝龙本体的浅蓝色 3D 体积光包围体（沿头部、28 节脊柱与前后两对悬浮鳍构建连续体积光场）。 */
    private static void collectBossAura(GlaucusBossEntity boss, Frustum frustum, float partialTick,
                                        List<BossAuraItem> out) {
        if (!boss.isChainInitialized()) {
            return;
        }
        boolean dying = boss.deathTime > 0 || !boss.isAlive();
        float deathAgeTicks = dying ? ((boss.deathTime - 1.0F) + partialTick) : 0.0F;
        GlaucusKinematics.NodePose[] segments = boss.getSegments();

        Vec3[] spinePos = new Vec3[8];
        float[] spineRad = new float[8];
        boolean anyActive = false;

        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

        for (int k = 0; k < AURA_SPINE_SEGMENTS.length; k++) {
            int segIdx = AURA_SPINE_SEGMENTS[k];
            GlaucusKinematics.NodePose pose = segIdx < 0 ? boss.getHeadPose() : segments[segIdx];
            Vec3 pos = pose.lerpPos(partialTick);
            float baseRad = segIdx < 0
                    ? 1.05F * GlaucusKinematics.HEAD_SCALE * GlaucusKinematics.WORLD_SCALE
                    : Math.max(0.32F, 0.92F * GlaucusKinematics.segmentRelScale(segIdx) * GlaucusKinematics.WORLD_SCALE);
            float alive = dying
                    ? Mth.clamp(1.0F - GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, segIdx + 1), 0.0F, 1.0F)
                    : 1.0F;
            float rad = baseRad * alive;
            spinePos[k] = pos;
            spineRad[k] = rad;
            if (rad > 0.01F) {
                anyActive = true;
                double reach = rad + BOSS_AURA_RADIUS;
                minX = Math.min(minX, pos.x - reach);
                minY = Math.min(minY, pos.y - reach);
                minZ = Math.min(minZ, pos.z - reach);
                maxX = Math.max(maxX, pos.x + reach);
                maxY = Math.max(maxY, pos.y + reach);
                maxZ = Math.max(maxZ, pos.z + reach);
            }
        }

        Vec3[] foreCenters = GlaucusFinLayout.FORE.lerpedFinGlowCenters(
                segments[GlaucusFinLayout.FORE.segment()], partialTick, boss.getFinPosture(false, partialTick));
        Vec3[] hindCenters = GlaucusFinLayout.HIND.lerpedFinGlowCenters(
                segments[GlaucusFinLayout.HIND.segment()], partialTick, boss.getFinPosture(true, partialTick));
        float foreAlive = dying
                ? Mth.clamp(1.0F - GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, 1 + GlaucusFinLayout.FORE.segment()), 0.0F, 1.0F)
                : 1.0F;
        float hindAlive = dying
                ? Mth.clamp(1.0F - GlaucusKinematics.computeDeathNodeProgress(deathAgeTicks, 1 + GlaucusFinLayout.HIND.segment()), 0.0F, 1.0F)
                : 1.0F;
        Vec3[] finPos = { foreCenters[0], foreCenters[1], hindCenters[0], hindCenters[1] };
        float[] finRad = {
                1.85F * GlaucusFinLayout.FORE.scale() * foreAlive,
                1.85F * GlaucusFinLayout.FORE.scale() * foreAlive,
                1.55F * GlaucusFinLayout.HIND.scale() * hindAlive,
                1.55F * GlaucusFinLayout.HIND.scale() * hindAlive
        };
        for (int f = 0; f < 4; f++) {
            if (finRad[f] > 0.01F) {
                anyActive = true;
                Vec3 p = finPos[f];
                double reach = finRad[f] + BOSS_AURA_RADIUS;
                minX = Math.min(minX, p.x - reach);
                minY = Math.min(minY, p.y - reach);
                minZ = Math.min(minZ, p.z - reach);
                maxX = Math.max(maxX, p.x + reach);
                maxY = Math.max(maxY, p.y + reach);
                maxZ = Math.max(maxZ, p.z + reach);
            }
        }
        if (!anyActive) {
            return;
        }

        AABB bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        if (!VolumetricRenderGeometry.isVisible(frustum, bounds)) {
            return;
        }
        float chargeGlow = dying ? 0.25F : boss.getChargeGlowRatio(partialTick);
        float intensity = 0.92F + 0.28F * chargeGlow;
        float timeSec = (boss.tickCount + partialTick) * 0.05F;
        float seed = ((boss.getId() * 0.618034F) % 1.0F + 1.0F) % 1.0F;
        out.add(new BossAuraItem(bounds, spinePos, spineRad, finPos, finRad, BOSS_AURA_RADIUS, intensity, timeSec, seed));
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

    private static void drawBossAuras(ShaderInstance shader, RenderTarget main, Matrix4f vertexMatrix,
                                      Vec3 camPos, List<BossAuraItem> items) {
        Matrix4f spine0 = new Matrix4f();
        Matrix4f spine1 = new Matrix4f();
        Matrix4f fins0 = new Matrix4f();
        Vector4f colTmp = new Vector4f();
        for (BossAuraItem item : items) {
            int sceneColorTex = captureSceneColor(main);
            if (sceneColorTex > 0) {
                shader.setSampler("SceneColor", sceneColorTex);
                setUniformSafe(shader, "UseSceneColor", 1.0F);
            } else {
                setUniformSafe(shader, "UseSceneColor", 0.0F);
            }

            for (int c = 0; c < 4; c++) {
                Vec3 p0 = item.spinePos[c].subtract(camPos);
                spine0.setColumn(c, colTmp.set((float) p0.x, (float) p0.y, (float) p0.z, item.spineRad[c]));
                Vec3 p1 = item.spinePos[c + 4].subtract(camPos);
                spine1.setColumn(c, colTmp.set((float) p1.x, (float) p1.y, (float) p1.z, item.spineRad[c + 4]));
                Vec3 pf = item.finPos[c].subtract(camPos);
                fins0.setColumn(c, colTmp.set((float) pf.x, (float) pf.y, (float) pf.z, item.finRad[c]));
            }
            if (shader.getUniform("Spine0") != null) shader.getUniform("Spine0").set(spine0);
            if (shader.getUniform("Spine1") != null) shader.getUniform("Spine1").set(spine1);
            if (shader.getUniform("Fins0") != null) shader.getUniform("Fins0").set(fins0);

            float minX = (float) (item.bounds.minX - camPos.x);
            float minY = (float) (item.bounds.minY - camPos.y);
            float minZ = (float) (item.bounds.minZ - camPos.z);
            float maxX = (float) (item.bounds.maxX - camPos.x);
            float maxY = (float) (item.bounds.maxY - camPos.y);
            float maxZ = (float) (item.bounds.maxZ - camPos.z);

            setUniformSafe(shader, "BoxMin", minX, minY, minZ);
            setUniformSafe(shader, "BoxMax", maxX, maxY, maxZ);
            setUniformSafe(shader, "AuraRadius", item.auraRadius);
            setUniformSafe(shader, "Intensity", item.intensity);
            setUniformSafe(shader, "Time", item.timeSec);
            setUniformSafe(shader, "Seed", item.seed);
            setUniformSafe(shader, "DetailScale", VolumetricRenderGeometry.detailScale(item.bounds, camPos));

            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            emitAxisAlignedRightHandedBox(vertexMatrix, buffer, minX, minY, minZ, maxX, maxY, maxZ);

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static void emitAxisAlignedRightHandedBox(Matrix4f matrix, BufferBuilder buffer,
                                                      float minX, float minY, float minZ,
                                                      float maxX, float maxY, float maxZ) {
        // 严格右手系外向 CCW 绕序（与 GL_FRONT 背面步进一致）
        emitTriQuad(matrix, buffer, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ); // +Z
        emitTriQuad(matrix, buffer, maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ); // -Z
        emitTriQuad(matrix, buffer, maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ); // +X
        emitTriQuad(matrix, buffer, minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ); // -X
        emitTriQuad(matrix, buffer, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ); // +Y
        emitTriQuad(matrix, buffer, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ); // -Y
    }

    private static void emitTriQuad(Matrix4f matrix, BufferBuilder buffer,
                                    float ax, float ay, float az,
                                    float bx, float by, float bz,
                                    float cx, float cy, float cz,
                                    float dx, float dy, float dz) {
        buffer.addVertex(matrix, ax, ay, az).setUv(0.0F, 0.0F);
        buffer.addVertex(matrix, bx, by, bz).setUv(1.0F, 0.0F);
        buffer.addVertex(matrix, cx, cy, cz).setUv(1.0F, 1.0F);
        buffer.addVertex(matrix, ax, ay, az).setUv(0.0F, 0.0F);
        buffer.addVertex(matrix, cx, cy, cz).setUv(1.0F, 1.0F);
        buffer.addVertex(matrix, dx, dy, dz).setUv(0.0F, 1.0F);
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
            setUniformSafe(shader, "VortexRadius", item.radius);
            setUniformSafe(shader, "Time", item.timeSec);
            setUniformSafe(shader, "ChargeProgress", item.chargeProgress);
            setUniformSafe(shader, "IsReleased", item.isReleased);
            setUniformSafe(shader, "Seed", item.seed);
            setUniformSafe(shader, "DetailScale", VolumetricRenderGeometry.detailScale(item.bounds, camPos));

            // 小涡流直接绘制。大涡流仅降低体积积分分辨率，核心双环、地形交界和引力透镜仍逐像素绘制。
            boolean split = item.radius * main.height >= 128.0 * relCenter.length()
                    && shader.getUniform("VolumePass") != null;
            shader.setSampler("VolumeLayer", 0);
            if (split) {
                try {
                    TextureTarget volume = getMaelstromVolumeTarget(main);
                    volume.bindWrite(true);
                    GL30.glClearBufferfv(GL11.GL_COLOR, 0, TRANSPARENT_BLACK);
                    // 积分本身输出预乘色和不透明度，主场景的混合模式会丢弃源 alpha。
                    RenderSystem.disableBlend();
                    setUniformSafe(shader, "ViewportSize", volume.width, volume.height);
                    setUniformSafe(shader, "VolumePass", 1.0F);
                    drawMaelstromBox(shader, vertexMatrix, relCenter, item.maxExtent);
                } finally {
                    main.bindWrite(true);
                    RenderSystem.enableBlend();
                    setUniformSafe(shader, "ViewportSize", main.width, main.height);
                }
                shader.setSampler("VolumeLayer", maelstromVolumeTarget);
            }
            setUniformSafe(shader, "VolumePass", split ? 2.0F : 0.0F);
            drawMaelstromBox(shader, vertexMatrix, relCenter, item.maxExtent);
        }
    }

    private static TextureTarget getMaelstromVolumeTarget(RenderTarget main) {
        int width = (main.width + 1) / 2;
        int height = (main.height + 1) / 2;
        if (maelstromVolumeTarget == null || maelstromVolumeTarget.width != width || maelstromVolumeTarget.height != height) {
            releaseTarget(maelstromVolumeTarget);
            maelstromVolumeTarget = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            maelstromVolumeTarget.setFilterMode(GL11.GL_LINEAR);
        }
        return maelstromVolumeTarget;
    }

    private static void drawMaelstromBox(ShaderInstance shader, Matrix4f vertexMatrix, Vec3 center, float extent) {
        BufferBuilder buffer = Tesselator.getInstance().begin(
                VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        VolumetricRenderGeometry.emitRightHandedBox(
                vertexMatrix, buffer, center, AXIS_X, AXIS_Y, AXIS_Z, extent, extent, extent);
        RenderSystem.setShader(() -> shader);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    // 32 个体积盒共 48 个 mat4，低于 GLSL 150 最低顶点 uniform 容量。
    // 前 32 个各存一套局部坐标轴和包围盒，后 16 个每两枚弹共享一个矩阵的四列。
    private static final int PROJECTILE_BATCH = 32;
    private static final float[] PROJECTILE_DATA = new float[PROJECTILE_BATCH * 24];
    // 三位依次为 X、Y、Z 正负号。按外向 CCW 绕序，仍由背面启动光线步进。
    private static final int[] BOX_CORNERS = {
            1, 5, 7, 3,  4, 0, 2, 6,  5, 4, 6, 7,
            0, 1, 3, 2,  3, 7, 6, 2,  0, 4, 5, 1
    };

    private static void drawProjectilesAndCharges(ShaderInstance shader, Matrix4f vertexMatrix, Vec3 camPos,
                                                  List<ProjectileOrChargeItem> items) {
        shader.safeGetUniform("BoxTransform").set(vertexMatrix);
        var data = shader.getUniform("ProjectileData");
        if (data == null) return;
        // 保持跨种类的远到近顺序，才不会改变发光层的混合结果。
        for (int first = 0; first < items.size(); first += PROJECTILE_BATCH) {
            int count = Math.min(PROJECTILE_BATCH, items.size() - first);
            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            for (int slot = 0; slot < count; slot++) {
                ProjectileOrChargeItem item = items.get(first + slot);
                VolumetricBox box = item.box;
                int p = slot * 16;
                putAxis(p, box.right(), box.span());
                putAxis(p + 4, box.up(), box.back());
                putAxis(p + 8, box.forward(), box.front());
                putAxis(p + 12, box.origin().subtract(camPos), item.kind);

                int m = PROJECTILE_BATCH * 16 + slot * 8;
                PROJECTILE_DATA[m] = item.radius;
                PROJECTILE_DATA[m + 1] = item.frontLen;
                PROJECTILE_DATA[m + 2] = item.backLen;
                PROJECTILE_DATA[m + 3] = item.timeSec;
                PROJECTILE_DATA[m + 4] = item.alpha;
                PROJECTILE_DATA[m + 5] = item.huePhase;
                PROJECTILE_DATA[m + 6] = item.seed;
                PROJECTILE_DATA[m + 7] = VolumetricRenderGeometry.detailScale(box.bounds(), camPos);

                for (int corner : BOX_CORNERS) {
                    float x = (corner & 4) != 0 ? box.span() : -box.span();
                    float y = (corner & 2) != 0 ? box.span() : -box.span();
                    float z = (corner & 1) != 0 ? box.front() : -box.back();
                    buffer.addVertex(x, y, z).setUv(slot, 0);
                }
            }
            data.set(PROJECTILE_DATA);
            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
    }

    private static void putAxis(int offset, Vec3 axis, float w) {
        PROJECTILE_DATA[offset] = (float) axis.x;
        PROJECTILE_DATA[offset + 1] = (float) axis.y;
        PROJECTILE_DATA[offset + 2] = (float) axis.z;
        PROJECTILE_DATA[offset + 3] = w;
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
        ShaderModCompat.bindSceneDepth(shader, depthTexId);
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

    private record BossAuraItem(AABB bounds, Vec3[] spinePos, float[] spineRad, Vec3[] finPos, float[] finRad,
                                float auraRadius, float intensity, float timeSec, float seed) {}

    private record MaelstromItem(Vec3 center, AABB bounds, Vec3 spinAxis, float radius, float maxExtent,
                                 float timeSec, float chargeProgress, float isReleased, float seed) {}

    private record ProjectileOrChargeItem(VolumetricBox box, float kind, float radius, float frontLen, float backLen,
                                          float timeSec, float alpha, float huePhase, float seed) {}

    private record SceneBatch(List<BossAuraItem> bossAuras, List<MaelstromItem> maelstroms,
                              List<ProjectileOrChargeItem> projectiles) {
        boolean isEmpty() {
            return bossAuras.isEmpty() && maelstroms.isEmpty() && projectiles.isEmpty();
        }
    }
}
