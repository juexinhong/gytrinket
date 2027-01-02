package com.gytrinket.gytrinket.client.effect.particle;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.config.ClientConfig;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;

import javax.annotation.Nullable;

/**
 * 立体护盾粒子渲染器（1.20.1 移植版）。
 * <p>
 * 三套形象，靠 {@code ClientConfig.SHIELD_PARTICLE_STYLE} 切换：
 * <ul>
 *   <li>0 = 三渲二水晶：14 面刻面六边形宝石（{@link ShieldShardMesh}）；</li>
 *   <li>1 = 旧立体宝石：历史贴图棱柱（{@link ShieldParticleTexturedRenderer}）；</li>
 *   <li>2 = 平面四边形：原版透明度渲染（最省性能）。</li>
 * </ul>
 * 体积渲染每帧按「常规 / 破裂」两组各画三次 draw call：光晕、本体、高光。
 * <p>
 * 与 1.21.1 的差异只在渲染 API：
 * {@code Tesselator.getInstance().getBuilder() + begin(...) + end()}、
 * 顶点链写 {@code vertex().uv().color().normal().endVertex()}、
 * {@code RenderSystem.getModelViewStack()} 是 {@link PoseStack} 且要 {@code applyModelViewMatrix()}。
 */
public class ShieldParticleRenderer {

    /**
     * 平面形象（style 3）用的贴图：1.0.9「真粒子」版那五帧六边形精灵。
     * <p>
     * 旧的 {@code shield_particle_1_*} 仍然被立体宝石形象引用，不要删。
     */
    static final ResourceLocation[] LEGACY_TEXTURES = {
        new ResourceLocation("gytrinket", "textures/particle/shield_particle_legacy_1_1.png"),
        new ResourceLocation("gytrinket", "textures/particle/shield_particle_legacy_1_2.png"),
        new ResourceLocation("gytrinket", "textures/particle/shield_particle_legacy_1_3.png"),
        new ResourceLocation("gytrinket", "textures/particle/shield_particle_legacy_1_4.png"),
        new ResourceLocation("gytrinket", "textures/particle/shield_particle_legacy_1_5.png")
    };

    /** 旧版 quadSize = 0.17（顶点在 ±quadSize 上，所以半边长就是 0.17） */
    private static final float LEGACY_HALF_SIZE = 0.17F;

    /** 旧版每刻 alpha *= 0.8，没有出现动画 */
    private static final float LEGACY_ALPHA_DECAY = 0.8F;

    // ===== 形象编号（与 ClientConfig 的 style 一致） =====
    /** 三渲二水晶（14 面网格 + 自定义着色器） */
    public static final int STYLE_CRYSTAL = 1;
    /** 立体宝石（贴图轮廓挤出的六棱柱） */
    public static final int STYLE_GEM = 2;
    /** 平面粒子（旧版真粒子观感） */
    public static final int STYLE_FLAT = 3;

    // ===== 外观参数 =====
    /** 粒子最大半径（格），与旧版一致 */
    private static final float SHARD_MAX_SIZE = 0.16F;
    /** 出现时的过冲量 */
    private static final float POP_OVERSHOOT = 1.15F;

    /** 复用的坐标暂存（渲染线程单线程，按线程各一份，免得每颗粒子都 new 一个数组） */
    static final ThreadLocal<float[]> CENTER = ThreadLocal.withInitial(() -> new float[3]);
    /** 翻滚方向暂存 */
    static final ThreadLocal<float[]> TUMBLE = ThreadLocal.withInitial(() -> new float[3]);

    /**
     * ViewRot 上传用的复用缓冲（避免每帧分配）。
     * <p>
     * 1.21.1 里 {@code new Matrix4f().rotation(conj(camera.rotation()))} 直接得到视图旋转；
     * 1.19.2 有两个坑：{@code new Matrix4f()} 是<b>零矩阵</b>（不是单位阵），而且
     * {@code Camera.rotation()} 的本地前向是 +Z（1.21.1 是 -Z，四元数差 180° 偏航）。
     * 直接照抄 1.21.1 的写法会上传一个全零矩阵，着色器里 {@code normalize(mat3(ViewRot) * N)}
     * 得到 NaN，菲涅尔/光带全崩——上一轮"整簇发白"就是这么来的。
     * <p>
     * 这里改从 {@link RenderSystem#getInverseViewRotationMatrix()} 取：GameRenderer 每帧把
     * 「世界渲染用视图 pose 的 3x3 逆」写进去，转置回来就是顶点实际用的视图旋转，
     * 天然包含 yaw/pitch/roll，与 1.21.1 的 ViewRot 同义且不可能对不上。
     */
    private static final FloatBuffer VIEW_ROT_SRC = ByteBuffer.allocateDirect(9 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final FloatBuffer VIEW_ROT_DST = ByteBuffer.allocateDirect(16 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final Matrix4f VIEW_ROT = new Matrix4f();

    static {
        VIEW_ROT.setIdentity();
    }

    public static void render(PoseStack poseStack,
                              MultiBufferSource bufferSource,
                              Camera camera,
                              float partialTicks) {
        if (ShaderModCompat.isRenderingShadows()) {
            return;
        }

        int style = ClientConfig.SHIELD_PARTICLE_STYLE.get();
        switch (style) {
            case STYLE_FLAT ->
                    // 旧版「真粒子」观感：五帧精灵 + 立式朝向 + 指数淡出
                    renderVanilla(poseStack, camera, partialTicks);
            case STYLE_GEM ->
                    // 立体宝石：贴图轮廓挤出的六棱柱
                    ShieldParticleTexturedRenderer.render(poseStack, camera, partialTicks);
            default ->
                    // 三渲二水晶
                    renderVolumetric(poseStack, camera, partialTicks);
        }
    }

    /**
     * 出现 / 消散 / 让位 的透明度包络 —— **三套形象共用这一份**。
     * <p>
     * 破裂碎片不走这份：它有自己的时间轴（顿住 → 炸开 → 坠落消散），
     * 见 {@link ShieldBreakAnim#alpha}。
     */
    static float particleAlpha(ShieldParticleData particle, float partialTicks) {
        float age = particle.age + partialTicks;
        if (age < 0.0F) {
            return 0.0F;
        }
        if (particle.isBreak()) {
            return globalOpacity() * ShieldBreakAnim.alpha(particle, age);
        }
        float lifeT = age / particle.lifetime;
        if (lifeT < 0.0F) {
            lifeT = 0.0F;
        }
        float appear = Math.min(1.0F, lifeT / 0.14F);
        float fadeIn = appear * appear * (3.0F - 2.0F * appear);
        float fadeOut = 1.0F - smoothstep((lifeT - 0.50F) / 0.50F);

        float leaving = 1.0F;
        if (particle.yielding) {
            float startAge = Math.max((float) particle.yieldMarkAge,
                    (float) ShieldParticleRenderManager.APPEAR_TICKS);
            float t = (age - startAge) / (float) ShieldParticleRenderManager.FADE_TICKS;
            t = t < 0.0F ? 0.0F : (t > 1.0F ? 1.0F : t);
            leaving = 1.0F - t;
        }
        return globalOpacity() * 0.95F * fadeIn * fadeOut * leaving;
    }

    /**
     * 粒子中心的世界坐标（三套形象共用）。
     * <p>
     * 常规粒子跟着主体走（实体插值位置 + 球心偏移 + 粒子偏移）；
     * 破裂碎片则锚在"碎掉的那一刻"的世界坐标上，自己沿球面法线飞出去 ——
     * 人被打飞了碎片也应该留在原地。
     */
    static void particleCenter(ShieldParticleData particle, @Nullable Entity entity,
                               float partialTicks, float[] out) {
        float age = particle.age + partialTicks;

        if (particle.anchored) {
            float dx = (float) particle.offsetX;
            float dy = (float) particle.offsetY;
            float dz = (float) particle.offsetZ;
            float radius = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (radius > 1.0E-4F) {
                dx /= radius;
                dy /= radius;
                dz /= radius;
            } else {
                dx = 0.0F;
                dy = 1.0F;
                dz = 0.0F;
                radius = 0.0F;
            }

            // 受击轴（球心 → 攻击者）：碎片沿它的反方向被击退
            float ax = (float) particle.axisX;
            float ay = (float) particle.axisY;
            float az = (float) particle.axisZ;
            float axisLen = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (axisLen > 1.0E-4F) {
                ax /= axisLen;
                ay /= axisLen;
                az /= axisLen;
            } else {
                ax = dx;
                ay = dy;
                az = dz;
            }

            // 切向 = 径向去掉受击轴分量：一圈粒子沿它"向四周扩散"
            float dot = dx * ax + dy * ay + dz * az;
            float tx = dx - ax * dot;
            float ty = dy - ay * dot;
            float tz = dz - az * dot;
            float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tLen > 1.0E-3F) {
                tx /= tLen;
                ty /= tLen;
                tz /= tLen;
            } else {
                // 正对冲击轴的那颗：没有切向可散，就交给随机散开
                tx = (float) particle.scatterX;
                ty = (float) particle.scatterY;
                tz = (float) particle.scatterZ;
                float sLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (sLen > 1.0E-3F) {
                    tx /= sLen;
                    ty /= sLen;
                    tz /= sLen;
                } else {
                    tx = 0.0F;
                    ty = 1.0F;
                    tz = 0.0F;
                }
            }

            float puff = ShieldBreakAnim.puff(particle, age);
            float spread = ShieldBreakAnim.spread(particle, age);
            float scatter = ShieldBreakAnim.scatter(particle, age);
            float recoil = ShieldBreakAnim.recoil(particle, age);

            float radial = radius + puff;
            out[0] = (float) particle.anchorX + dx * radial + tx * spread
                    + particle.scatterX * scatter - ax * recoil;
            out[1] = (float) particle.anchorY + dy * radial + ty * spread
                    + particle.scatterY * scatter - ay * recoil
                    - ShieldBreakAnim.droop(particle, age);
            out[2] = (float) particle.anchorZ + dz * radial + tz * spread
                    + particle.scatterZ * scatter - az * recoil;
            return;
        }

        if (entity == null) {
            out[0] = out[1] = out[2] = 0.0F;
            return;
        }
        double entityX = entity.xOld + (entity.getX() - entity.xOld) * partialTicks;
        double entityY = entity.yOld + (entity.getY() - entity.yOld) * partialTicks;
        double entityZ = entity.zOld + (entity.getZ() - entity.zOld) * partialTicks;
        out[0] = (float) (entityX + particle.originOffsetX + particle.offsetX);
        out[1] = (float) (entityY + particle.originOffsetY + particle.offsetY);
        out[2] = (float) (entityZ + particle.originOffsetZ + particle.offsetZ);
    }

    /**
     * 破裂碎片的尺寸倍率（三套形象共用）：常规粒子返回 1（各形象自己算自己的大小）。
     */
    static float breakSizeMul(ShieldParticleData particle, float partialTicks) {
        if (!particle.isBreak()) {
            return 1.0F;
        }
        return ShieldBreakAnim.sizeMul(particle, particle.age + partialTicks);
    }

    /** 破裂碎片的白热程度（0..1）；常规粒子恒为 0 */
    static float breakHeat(ShieldParticleData particle, float partialTicks) {
        if (!particle.isBreak()) {
            return 0.0F;
        }
        return ShieldBreakAnim.heat(particle, particle.age + partialTicks);
    }

    /**
     * 破裂碎片的翻滚姿态：把自身法线绕一条<b>垂直于它</b>的轴转一个角度。
     * <p>
     * 只做面内自旋的话，六边形始终正对同一个方向，侧面看就是一张薄片在原地转；
     * 再叠上这条翻面旋转，碎片才会真正翻过来翻过去，像被打飞的碎块。
     * 常规粒子原样返回。
     * <p>
     * 1.19.2 的 {@link Vector3f} 没有 {@code rotateAxis}，所以用纯浮点的 Rodrigues 公式：
     * {@code v' = v·cosθ + (k×v)·sinθ + k·(k·v)·(1-cosθ)}，k 为与法线垂直的单位轴。
     */
    static void tumbleDirection(ShieldParticleData particle, float age,
                                float x, float y, float z, float[] out) {
        out[0] = x;
        out[1] = y;
        out[2] = z;
        rotateShard(particle, age, x, y, z, out);
    }

    static void cellRight(ShieldParticleData particle, float age, float[] out) {
        out[0] = (float) particle.cellRight.x;
        out[1] = (float) particle.cellRight.y;
        out[2] = (float) particle.cellRight.z;
        rotateShard(particle, age, (float) particle.offsetX, (float) particle.offsetY, (float) particle.offsetZ, out);
    }

    private static void rotateShard(ShieldParticleData particle, float age,
                                    float x, float y, float z, float[] out) {
        if (!particle.isBreak()) {
            return;
        }
        float angle = ShieldBreakAnim.tumble(particle, age);
        if (angle == 0.0F) {
            return;
        }
        // 翻滚轴 = 法线 × 一个跟种子有关的固定方向（保证与法线垂直，且每颗方向不同）
        float h = particle.breakPhase * 6.2831855F;
        float hx = (float) Math.cos(h);
        float hy = 0.35F + 0.45F * particle.seedB;
        float hz = (float) Math.sin(h);
        float kx = y * hz - z * hy;
        float ky = z * hx - x * hz;
        float kz = x * hy - y * hx;
        float kLen = (float) Math.sqrt(kx * kx + ky * ky + kz * kz);
        if (kLen < 1.0E-4F) {
            return;
        }
        kx /= kLen;
        ky /= kLen;
        kz /= kLen;

        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        float oneMinusCos = 1.0F - cos;
        float vx = out[0], vy = out[1], vz = out[2];
        float dot = kx * vx + ky * vy + kz * vz;
        // k × v
        float cx = ky * vz - kz * vy;
        float cy = kz * vx - kx * vz;
        float cz = kx * vy - ky * vx;
        out[0] = vx * cos + cx * sin + kx * dot * oneMinusCos;
        out[1] = vy * cos + cy * sin + ky * dot * oneMinusCos;
        out[2] = vz * cos + cz * sin + kz * dot * oneMinusCos;
    }

    /** 全局透明度系数（0..1）：客户端配置里的百分比，叠在三套形象各自的透明度上 */
    static float globalOpacity() {
        if (!ClientConfig.isLoaded()) {
            return 1.0F;
        }
        int percent = ClientConfig.SHIELD_PARTICLE_OPACITY.get();
        if (percent >= 100) {
            return 1.0F;
        }
        if (percent <= 0) {
            return 0.0F;
        }
        return percent / 100.0F;
    }

    // ===== 旧版粒子观感（平面四边形，style 3） =====

    private static void renderVanilla(PoseStack poseStack,
                                      Camera camera,
                                      float partialTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 cameraPos = (camera != null ? camera : mc.gameRenderer.getMainCamera()).getPosition();

        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        renderVanillaQuads(poseStack.last().pose(), partialTicks);
        poseStack.popPose();
    }

    /**
     * 平面形象（style 3）本体：复刻 1.0.9 那版「真粒子」的观感。
     * <p>
     * 旧版 {@code ShieldParticle} 是注册进粒子引擎的 {@code TextureSheetParticle}，
     * 这里不真的换成真粒子，只把它当时的渲染规则照搬：
     * <ul>
     *   <li><b>尺寸</b>：{@code quadSize = 0.17} 恒定，出现即满尺寸，没有放大动画；</li>
     *   <li><b>朝向</b>：绕 Y 偏航 + 绕 X 俯仰（旧版自定义 FacingCameraMode），
     *       六边形的竖边始终落在竖直平面里；</li>
     *   <li><b>透明度</b>：每刻 {@code alpha *= 0.8} 指数衰减，没有淡入；</li>
     *   <li><b>材质</b>：默认随年龄每 2 刻换一帧（1→5 后停在最后一帧）；
     *       开「随机材质」则退化成旧版的整颗随机取帧、寿命内不换帧；</li>
     *   <li><b>单颗</b>：每处只画一颗（旧版的「每处连发两颗」双倍规则已取消）；</li>
     *   <li><b>无辉光层</b>：旧版没有额外加色光晕，亮边全靠贴图自己带。</li>
     * </ul>
     * 跟随主体与让位机制保持不变。
     */
    private static void renderVanillaQuads(Matrix4f matrix, float partialTicks) {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        if (manager.getParticles().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);

        for (ShieldParticleData particle : manager.getParticles()) {
            Entity entity = mc.level.getEntity(particle.entityId);
            if (entity == null && !particle.anchored) continue;

            float alpha = legacyAlpha(particle, partialTicks);
            if (alpha <= 0.004F) continue;

            boolean breaking = particle.isBreak();
            float age = particle.age + partialTicks;

            // 材质帧：随机机制 = 整颗随机一帧（旧版做法）；否则随年龄每 2 刻换一帧 1→5。
            // 破裂碎片切帧快一倍（1 刻一帧）：碎片翻滚时贴图跟着闪，才像裂开的白亮断面。
            int frame;
            if (breaking) {
                frame = ClientConfig.SHIELD_PARTICLE_FLAT_RANDOM_TEXTURE.get()
                        ? legacyFrame(particle.seedA)
                        : legacyFrameByAge((int) (age * 2.0F));
            } else {
                frame = ClientConfig.SHIELD_PARTICLE_FLAT_RANDOM_TEXTURE.get()
                        ? legacyFrame(particle.seedA)
                        : legacyFrameByAge(particle.age);
            }

            float[] center = CENTER.get();
            particleCenter(particle, entity, partialTicks, center);
            float px = center[0];
            float py = center[1];
            float pz = center[2];

            // 球心指向粒子的单位方向（= 旧版 this.dirX/dirY/dirZ）
            float dx = (float) particle.offsetX;
            float dy = (float) particle.offsetY;
            float dz = (float) particle.offsetZ;
            float r = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float nx = 0.0F, ny = 1.0F, nz = 0.0F;
            if (r > 1.0E-4F) {
                nx = dx / r;
                ny = dy / r;
                nz = dz / r;
            }
            if (breaking) {
                // 破裂碎片：先按破裂时间轴整体翻滚，再把朝向落到四边形上
                float[] tumbled = TUMBLE.get();
                tumbleDirection(particle, age, nx, ny, nz, tumbled);
                nx = tumbled[0];
                ny = tumbled[1];
                nz = tumbled[2];
            }

            float[] right = TUMBLE.get();
            cellRight(particle, age, right);
            float rightX = -right[0], rightY = -right[1], rightZ = -right[2];
            float upX = right[1] * nz - right[2] * ny;
            float upY = right[2] * nx - right[0] * nz;
            float upZ = right[0] * ny - right[1] * nx;

            float half = LEGACY_HALF_SIZE;
            if (breaking) {
                // 破裂碎片：同一套节奏里翻滚 —— 在面内转一个角度，尺寸跟着缩放曲线走
                half = LEGACY_HALF_SIZE * breakSizeMul(particle, partialTicks);
                float ang = ShieldBreakAnim.spin(particle, age);
                float ca = (float) Math.cos(ang);
                float sa = (float) Math.sin(ang);
                float rx = rightX * ca + upX * sa;
                float ry = rightY * ca + upY * sa;
                float rz = rightZ * ca + upZ * sa;
                float ux = upX * ca - rightX * sa;
                float uy = upY * ca - rightY * sa;
                float uz = upZ * ca - rightZ * sa;
                rightX = rx; rightY = ry; rightZ = rz;
                upX = ux; upY = uy; upZ = uz;
            }

            int color = ShieldShardMesh.packColor(1.0F, 1.0F, 1.0F, alpha);
            drawLegacyQuad(matrix, px, py, pz, rightX, rightY, rightZ, upX, upY, upZ, half, color, frame);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** 旧版五帧里按 seed 随机取一帧 */
    private static int legacyFrame(float seed) {
        int frame = (int) (seed * LEGACY_TEXTURES.length);
        if (frame < 0) {
            return 0;
        }
        return Math.min(frame, LEGACY_TEXTURES.length - 1);
    }

    /** 随年龄换帧：每 2 刻换一帧，1→5，之后停在最后一帧 */
    private static int legacyFrameByAge(int age) {
        if (age <= 0) {
            return 0;
        }
        return Math.min(age / 2, LEGACY_TEXTURES.length - 1);
    }

    /** 旧版一颗四边形：{@code halfSize} 就是半边长，顶点在 ±halfSize 上 */
    private static void drawLegacyQuad(Matrix4f matrix,
                                       float px, float py, float pz,
                                       float rightX, float rightY, float rightZ,
                                       float upX, float upY, float upZ,
                                       float halfSize, int color, int frame) {
        RenderSystem.setShaderTexture(0, LEGACY_TEXTURES[frame]);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        // 右下
        buffer.vertex(matrix,
                        px + halfSize * (rightX - upX),
                        py + halfSize * (rightY - upY),
                        pz + halfSize * (rightZ - upZ))
              .uv(1.0F, 1.0F).color(color).endVertex();
        // 右上
        buffer.vertex(matrix,
                        px + halfSize * (rightX + upX),
                        py + halfSize * (rightY + upY),
                        pz + halfSize * (rightZ + upZ))
              .uv(1.0F, 0.0F).color(color).endVertex();
        // 左上
        buffer.vertex(matrix,
                        px + halfSize * (-rightX + upX),
                        py + halfSize * (-rightY + upY),
                        pz + halfSize * (-rightZ + upZ))
              .uv(0.0F, 0.0F).color(color).endVertex();
        // 左下
        buffer.vertex(matrix,
                        px + halfSize * (-rightX - upX),
                        py + halfSize * (-rightY - upY),
                        pz + halfSize * (-rightZ - upZ))
              .uv(0.0F, 1.0F).color(color).endVertex();

        BufferUploader.drawWithShader(buffer.end());
    }

    /**
     * 旧版透明度：每刻 {@code alpha *= 0.8}，没有出现动画。
     * 让位是后来才有的机制，这里作为额外系数叠上去。
     * <p>
     * 破裂碎片不走指数衰减：它要跟着破裂时间轴走（前段几乎全不透明、后段才散掉），
     * 否则刚炸开就只剩一点点亮度，看不出"碎"。
     */
    static float legacyAlpha(ShieldParticleData particle, float partialTicks) {
        if (particle.isBreak()) {
            float age = particle.age + partialTicks;
            if (age < 0.0F) {
                return 0.0F;
            }
            float alpha = ShieldBreakAnim.alpha(particle, age) * globalOpacity();
            if (particle.yielding) {
                float t = (age - particle.yieldMarkAge) / (float) ShieldParticleRenderManager.FADE_TICKS;
                t = t < 0.0F ? 0.0F : (t > 1.0F ? 1.0F : t);
                alpha *= 1.0F - t;
            }
            return alpha;
        }
        float alpha = (float) Math.pow(LEGACY_ALPHA_DECAY, particle.age);
        if (alpha <= 0.004F) {
            return 0.0F;
        }
        if (particle.yielding) {
            float age = particle.age + partialTicks;
            float t = (age - particle.yieldMarkAge) / (float) ShieldParticleRenderManager.FADE_TICKS;
            t = t < 0.0F ? 0.0F : (t > 1.0F ? 1.0F : t);
            alpha *= 1.0F - t;
        }
        return alpha * globalOpacity();
    }

    // ===== 体积渲染（六边形晶体 + 光晕） =====

    /**
     * 光影模式：使用保存的矩阵（Iris composite 之前捕获的）渲染。
     * <p>
     * 顶点矩阵必须用 <b>事件 PoseStack</b>（= 相机旋转 R），不能用
     * {@code RenderSystem.getModelViewStack()}：
     * 1.19.2 的 GameRenderer 为 renderLevel 单独 new 了一个 PoseStack，AFTER_PARTICLES
     * 时 RenderSystem 的 modelview 栈基座是单位阵（ModelViewMat = I，CPU 已经乘过视图矩阵）；
     * 只有事件 PoseStack 里才是相机旋转。照搬 1.20.1（那边的 modelview 栈就是事件栈）会
     * 用单位阵当顶点矩阵，表现为整簇粒子不随镜头旋转、像贴在屏幕上。
     * 顶点 = R × T(-camPos)，同时把 modelview 置单位阵，等价于非光影路径。
     */
    public static void renderWithSavedMatrices(PoseStack poseStack,
                                               MultiBufferSource bufferSource,
                                               Camera camera,
                                               float partialTicks,
                                               Matrix4f savedProjection,
                                               Matrix4f savedModelView,
                                               Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) return;

        Matrix4f irisProjection = RenderSystem.getProjectionMatrix().copy();

        RenderSystem.setProjectionMatrix(savedProjection);
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        modelViewStack.last().pose().setIdentity();
        RenderSystem.applyModelViewMatrix();

        Minecraft mc = Minecraft.getInstance();
        Camera cam = camera != null ? camera : mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = cam.getPosition();

        Matrix4f matrix = savedPoseStackMat.copy();
        // 注意：1.19.2 的 com.mojang Matrix4f.translate(Vector3f) 只是把平移量直接加到
        // m03/m13/m23（不平移旋转），与 PoseStack.translate 的 multiplyWithTranslation 不是
        // 一回事。非光影路径走的是 PoseStack.translate，这里必须用同一个原语，否则顶点会被
        // 放到离相机很远的位置（表现为整簇不可见）。
        matrix.multiplyWithTranslation((float) -cameraPos.x, (float) -cameraPos.y, (float) -cameraPos.z);
        int style = ClientConfig.SHIELD_PARTICLE_STYLE.get();
        if (style == STYLE_GEM) {
            ShieldParticleTexturedRenderer.renderWithMatrix(matrix, cameraPos, partialTicks);
        } else if (style == STYLE_FLAT) {
            // 平面粒子：用同一份矩阵直接画四边形，保证和另外两套形象同位置、同动画
            renderVanillaQuads(matrix, partialTicks);
        } else {
            drawParticles(matrix, cam, partialTicks);
        }

        modelViewStack.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(irisProjection);
    }

    private static void renderVolumetric(PoseStack poseStack, Camera camera, float partialTicks) {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        if (manager.getParticles().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Camera cam = camera != null ? camera : mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = cam.getPosition();

        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        drawParticles(poseStack.last().pose(), cam, partialTicks);
        poseStack.popPose();
    }

    private static void drawParticles(Matrix4f matrix, Camera camera, float partialTicks) {
        ShieldParticleRenderManager manager = ShieldParticleRenderManager.getInstance();
        if (manager.getParticles().isEmpty()) return;

        // 1.20.1 的 ShaderInstance.apply() 会按 JSON 里的 blend 覆盖 RenderSystem 的混合状态，
        // 而自定义 uniform（PassMode / ViewRot）在这条管线里不可靠，所以三个 Pass 各用一个
        // ShaderInstance：同一套 vsh/fsh，只靠 JSON 里的 blend + PassMode 初值区分。
        //
        // ⚠ 本体（shield_glass.json）的 blend 必须写成 separateBlend（显式给 srcalpha/dstalpha，
        // 因子与 alpha 混合等价）。原因：BlendMode 有全局 lastApplied 缓存，值相等时 apply()
        // 直接 return 不下发 GL 状态；本体的 (srcalpha, 1-srcalpha) 与原生 shader 值相等，
        // 会被跳过、实际沿用上一个 Pass（光晕）的加色混合 → 实机白天整簇发白、没有暗面。
        // separate 模式不等于任何原生模式，每次都会重新下发。**不要"精简"回单项写法。**
        ShaderInstance bodyShader = ModShaders.getShieldGlassShader();
        ShaderInstance addShader = ModShaders.getShieldGlassAddShader();
        ShaderInstance hiShader = ModShaders.getShieldGlassHiShader();
        if (bodyShader == null || addShader == null || hiShader == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Matrix4f viewRotMatrix = computeViewRotation();
        float gemTime = animationTime(mc, partialTicks);
        float styleUniform = 0.0F;   // 立体宝石走贴图棱柱渲染器，这套网格只画三渲二水晶
        setCommonUniforms(bodyShader, viewRotMatrix, gemTime, styleUniform);
        setCommonUniforms(addShader, viewRotMatrix, gemTime, styleUniform);
        setCommonUniforms(hiShader, viewRotMatrix, gemTime, styleUniform);

        Quaternion camRotation = new Quaternion(camera.rotation());
        Vector3f camRight = new Vector3f(1.0F, 0.0F, 0.0F);
        camRight.transform(camRotation);
        Vector3f camUp = new Vector3f(0.0F, 1.0F, 0.0F);
        camUp.transform(camRotation);
        Vector3f camForward = new Vector3f(0.0F, 0.0F, -1.0F);
        camForward.transform(camRotation);
        Vec3 cameraPos = camera.getPosition();

        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        // ---- 收集本帧所有粒子姿态，按"常规 / 破裂"分组，并按到摄像机的距离由远到近排序 ----
        // 半透明叠加必须"远的先画、近的后画"，否则背面的晶体会盖住正面的。
        java.util.List<Pose> normalPoses = new java.util.ArrayList<>();
        java.util.List<Pose> breakPoses = new java.util.ArrayList<>();
        for (ShieldParticleData particle : manager.getParticles()) {
            // 破裂碎片锚在世界坐标上，主体实体掉出客户端视野（跑远 / 卸载）也照样画完
            Entity entity = mc.level.getEntity(particle.entityId);
            if (entity == null && !particle.anchored) continue;
            Pose pose = new Pose();
            if (!computePose(particle, entity, partialTicks, cameraPos, camUp, camForward, pose)) continue;
            float ddx = (float) (cameraPos.x - pose.x);
            float ddy = (float) (cameraPos.y - pose.y);
            float ddz = (float) (cameraPos.z - pose.z);
            pose.distSq = ddx * ddx + ddy * ddy + ddz * ddz;
            if (particle.isBreak()) {
                breakPoses.add(pose);
            } else {
                normalPoses.add(pose);
            }
        }
        if (normalPoses.isEmpty() && breakPoses.isEmpty()) return;
        normalPoses.sort((a, b) -> Float.compare(b.distSq, a.distSq));
        breakPoses.sort((a, b) -> Float.compare(b.distSq, a.distSq));

        // 破裂那一簇共用一个"白热"值：炸开的一瞬整层壳发白，半秒内退干净。
        // 一块壳里的碎片年龄差不超过 3 刻，用一个值足够；这样水晶形象仍然只有
        // 每个分组 3 次 draw call。
        float breakHeat = 0.0F;
        for (Pose pose : breakPoses) {
            breakHeat = Math.max(breakHeat, pose.heat);
        }

        // ---- Pass 1: 加色光晕 ----
        // 三个 Pass 各用一个 ShaderInstance（见上）：每组画之前把该组的白热值写进 BreakHeat。
        // 1.19.2 的 BlendMode 同样有 lastApplied 缓存缺陷（仅 opaque 变化时刷新），在每个 Pass 前显式设置混合，
        // 避免第二帧光晕继承本体 alpha 混合导致黑斑（与 1.20.1 对齐）。
        setPassMode(addShader, 1.0F);
        RenderSystem.setShader(() -> addShader);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        drawHaloPass(addShader, normalPoses, matrix, camRight, camUp, 0.0F);
        drawHaloPass(addShader, breakPoses, matrix, camRight, camUp, breakHeat);

        // ---- Pass 2: 晶体本体（半透明，由远到近叠加）----
        setPassMode(bodyShader, 0.0F);
        RenderSystem.setShader(() -> bodyShader);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        BufferBuilder.RenderedBuffer normalHighlight = drawBodyPass(bodyShader, normalPoses, matrix, 0.0F);
        BufferBuilder.RenderedBuffer breakHighlight = drawBodyPass(bodyShader, breakPoses, matrix, breakHeat);

        // ---- Pass 3: 加色高光（切面反射 / 倒角棱线 / 虹彩）----
        setPassMode(hiShader, 2.0F);
        RenderSystem.setShader(() -> hiShader);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        drawHighlightPass(hiShader, normalHighlight, 0.0F);
        drawHighlightPass(hiShader, breakHighlight, breakHeat);

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** 光晕 Pass：破裂碎片的加色光晕会随白热一起放大 */
    private static void drawHaloPass(ShaderInstance shader,
                                     java.util.List<Pose> poses, Matrix4f matrix,
                                     Vector3f camRight, Vector3f camUp, float heat) {
        if (poses.isEmpty()) {
            return;
        }
        setBreakHeat(shader, heat);
        BufferBuilder haloBuffer = Tesselator.getInstance().getBuilder();
        haloBuffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (Pose pose : poses) {
            ShieldShardMesh.buildHalo(haloBuffer, matrix, pose.x, pose.y, pose.z,
                    camRight, camUp, pose.dir,
                    pose.size * (1.0F + 0.30F * pose.heat), pose.alpha,
                    pose.seedA, pose.seedB, pose.heightT);
        }
        BufferUploader.drawWithShader(haloBuffer.end());
    }

    /** 本体和高光共用同一帧的顶点，但仍按原顺序绘制、分别设置混合和白热。 */
    @Nullable
    private static BufferBuilder.RenderedBuffer drawBodyPass(ShaderInstance shader,
                                                             java.util.List<Pose> poses, Matrix4f matrix, float heat) {
        if (poses.isEmpty()) {
            return null;
        }
        setBreakHeat(shader, heat);
        BufferBuilder bodyBuffer = Tesselator.getInstance().getBuilder();
        bodyBuffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (Pose pose : poses) {
            emitShard(bodyBuffer, matrix, pose);
        }
        BufferBuilder.RenderedBuffer body = bodyBuffer.end();
        BufferBuilder.RenderedBuffer highlight = ShieldShardMesh.copyForHighlight(body);
        BufferUploader.drawWithShader(body);
        return highlight;
    }

    private static void drawHighlightPass(ShaderInstance shader, @Nullable BufferBuilder.RenderedBuffer highlight, float heat) {
        if (highlight == null) return;
        setBreakHeat(shader, heat);
        BufferUploader.drawWithShader(highlight);
    }

    /** 破裂白热：0 = 常规水晶，1 = 刚碎开的白热瞬间（着色器里化作白光与炸裂纹） */
    private static void setBreakHeat(ShaderInstance shader, float heat) {
        Uniform u = shader.getUniform("BreakHeat");
        if (u != null) {
            u.set(heat);
        }
    }

    /**
     * 视图旋转矩阵（世界 → 视图），等价于 1.21.1 的
     * {@code new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()))}。
     * <p>
     * 取 {@code RenderSystem.getInverseViewRotationMatrix()} 的转置：GameRenderer 用它做
     * 3D 顶点着色（求逆后给 shader 的 IViewRotMat），所以它和顶点实际经历的旋转完全一致，
     * 也包含 Forge 相机角度事件改过的 roll。
     */
    private static Matrix4f computeViewRotation() {
        Matrix3f inverseViewRotation = RenderSystem.getInverseViewRotationMatrix();
        inverseViewRotation.store(VIEW_ROT_SRC);
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float value;
                if (col == 3 || row == 3) {
                    value = (col == row) ? 1.0F : 0.0F;
                } else {
                    // SRC 是列主序的 inv；转置后 view(row,col) = inv(col,row)
                    value = VIEW_ROT_SRC.get(row * 3 + col);
                }
                VIEW_ROT_DST.put(col * 4 + row, value);
            }
        }
        VIEW_ROT.load(VIEW_ROT_DST);
        return VIEW_ROT;
    }

    /** 三个 Pass 共用：视角旋转矩阵 / 动画时间 / 形象 */
    private static void setCommonUniforms(ShaderInstance shader, Matrix4f viewRot, float gemTime, float styleUniform) {
        Uniform u;
        if ((u = shader.getUniform("ViewRot")) != null) {
            u.set(viewRot);
        }
        if ((u = shader.getUniform("GemTime")) != null) {
            u.set(gemTime);
        }
        if ((u = shader.getUniform("StyleMode")) != null) {
            u.set(styleUniform);
        }
    }

    private static void setPassMode(ShaderInstance shader, float mode) {
        Uniform u = shader.getUniform("PassMode");
        if (u != null) {
            u.set(mode);
        }
    }

    /** 三渲二水晶的 14 面网格（立体宝石走 ShieldParticleTexturedRenderer，不在这里） */
    private static void emitShard(BufferBuilder buffer, Matrix4f matrix, Pose pose) {
        ShieldShardMesh.buildShard(buffer, matrix, pose.x, pose.y, pose.z,
                pose.right, pose.up, pose.dir,
                pose.size, pose.alpha, pose.seedA, pose.seedB, pose.heightT,
                pose.viewX, pose.viewY, pose.viewZ);
    }

    private static float animationTime(Minecraft mc, float partialTicks) {
        long gameTime = mc.level != null ? mc.level.getGameTime() : 0L;
        float seconds = (gameTime + partialTicks) * 0.05F;
        return seconds % 1200.0F;
    }

    /** 每颗粒子的几何/动画状态 */
    private static final class Pose {
        float x, y, z;
        float viewX, viewY, viewZ;
        final Vector3f right = new Vector3f();
        final Vector3f up = new Vector3f();
        final Vector3f dir = new Vector3f();
        float size, alpha, heightT, seedA, seedB;
        /** 破裂白热程度（0..1）；常规粒子恒为 0 */
        float heat;
        /** 到摄像机的距离平方，用于由远到近排序 */
        float distSq;
    }

    /**
     * 计算粒子当前的姿态：位置、六边形平面基向量、尺寸与透明度。
     * 平面基向量与旧版完全一致（由球面法线推导），保证外形不变。
     * <p>
     * 破裂碎片只改"往哪飞、多大、多亮、转过多少"，基向量的构造方式完全不变 ——
     * 这样它和水晶 / 立体宝石两套网格仍然是同一颗宝石，只是碎了出去。
     */
    private static boolean computePose(ShieldParticleData particle, @Nullable Entity entity, float partialTicks,
                                       Vec3 cameraPos, Vector3f camUp, Vector3f camForward, Pose out) {
        boolean breaking = particle.isBreak();
        float age = particle.age + partialTicks;
        if (age < 0.0F) {
            return false;
        }
        float lifeT = age / particle.lifetime;
        if (lifeT >= 1.0F) {
            return false;
        }
        if (lifeT < 0.0F) {
            lifeT = 0.0F;
        }

        // 透明度：出现 / 消散 / 让位 / 破裂，统一走 particleAlpha（三套形象共用）
        out.alpha = particleAlpha(particle, partialTicks);
        if (out.alpha <= 0.004F) {
            return false;
        }

        float sizeJitter = 0.92F + particle.seedB * 0.16F;
        if (breaking) {
            // 破裂碎片：尺寸不吃"弹出曲线"，走自己的顿住 → 炸开 → 缩小收尾
            out.size = SHARD_MAX_SIZE * breakSizeMul(particle, partialTicks) * sizeJitter;
        } else {
            // 弹出曲线：easeOutBack
            float appear = Math.min(1.0F, lifeT / 0.14F);
            float a1 = appear - 1.0F;
            float c1 = POP_OVERSHOOT;
            float c3 = c1 + 1.0F;
            float pop = 1.0F + c3 * a1 * a1 * a1 + c1 * a1 * a1;
            if (pop < 0.0F) {
                pop = 0.0F;
            }
            out.size = SHARD_MAX_SIZE * pop * sizeJitter;
        }
        out.seedA = particle.seedA;
        out.seedB = particle.seedB;
        out.heat = breakHeat(particle, partialTicks);
        // 三渲二水晶的垂直色带：粒子生成在半径 1 的球面上，offsetY 就是它的"海拔"。
        float altitude = 0.5F + 0.5F * (float) particle.offsetY;
        out.heightT = altitude < 0.0F ? 0.0F : (altitude > 1.0F ? 1.0F : altitude);

        // 位置：常规粒子跟随主体，破裂碎片锚在碎掉的位置上（见 particleCenter）
        float[] center = CENTER.get();
        particleCenter(particle, entity, partialTicks, center);
        out.x = center[0];
        out.y = center[1];
        out.z = center[2];

        // 指向摄像机的方向（用于正反面/侧面剔除）
        float vx = (float) (cameraPos.x - out.x);
        float vy = (float) (cameraPos.y - out.y);
        float vz = (float) (cameraPos.z - out.z);
        float vlen = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vlen > 1.0E-4F) {
            out.viewX = vx / vlen;
            out.viewY = vy / vlen;
            out.viewZ = vz / vlen;
        } else {
            out.viewX = 0.0F;
            out.viewY = 0.0F;
            out.viewZ = 1.0F;
        }

        // 球面法线（粒子指向球心方向的反向），与旧版一致
        float dx = (float) (particle.offsetX);
        float dy = (float) (particle.offsetY);
        float dz = (float) (particle.offsetZ);
        float r = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float dirX, dirY, dirZ;
        if (r > 1.0E-4F) {
            dirX = dx / r;
            dirY = dy / r;
            dirZ = dz / r;
        } else {
            dirX = 0.0F;
            dirY = 1.0F;
            dirZ = 0.0F;
        }
        if (breaking) {
            // 破裂碎片先整体翻滚：法线翻过去，六边形/棱柱才会翻面而不是一张薄片原地转
            float[] tumbled = TUMBLE.get();
            tumbleDirection(particle, age, dirX, dirY, dirZ, tumbled);
            dirX = tumbled[0];
            dirY = tumbled[1];
            dirZ = tumbled[2];
        }
        // 球面排列：法线 = 粒子相对球心的方向
        out.dir.set(dirX, dirY, dirZ);

        float[] right = TUMBLE.get();
        cellRight(particle, age, right);
        float rx = right[0], ry = right[1], rz = right[2];
        float ux = ry * dirZ - rz * dirY;
        float uy = rz * dirX - rx * dirZ;
        float uz = rx * dirY - ry * dirX;
        if (breaking) {
            float angle = ShieldBreakAnim.spin(particle, age);
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            out.up.set(ux * cos + rx * sin, uy * cos + ry * sin, uz * cos + rz * sin);
            out.right.set(rx * cos - ux * sin, ry * cos - uy * sin, rz * cos - uz * sin);
        } else {
            out.up.set(ux, uy, uz);
            out.right.set(rx, ry, rz);
        }
        return true;
    }

    private static float smoothstep(float t) {
        float x = t < 0.0F ? 0.0F : (t > 1.0F ? 1.0F : t);
        return x * x * (3.0F - 2.0F * x);
    }
}
