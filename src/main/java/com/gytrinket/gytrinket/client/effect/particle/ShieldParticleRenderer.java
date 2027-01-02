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
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 护盾粒子渲染器（三套形象）。
 * <p>
 * <b>style 0 / 1（立体）</b>：外形保持旧版——贴图轮廓挤出的六边形棱柱（带 0.06 格厚度）。
 * 材质换成「三渲二水晶」质感（参考 BV1izTWzbEsV《blender三渲二水晶-风格化》成片）：
 * <ol>
 *   <li>垂直色带：壳底深蓝 → 中段蓝 → 上段青 → 壳顶近白；</li>
 *   <li>三渲二光照：光照量化成 3 档，逐三角面法线让每档正好落在一个切面上；</li>
 *   <li>轮廓辉光 + 刻面棱线 + 裂纹（Voronoi）+ 加色 Bloom 光晕。</li>
 * </ol>
 * 每帧只有三次 draw call：光晕、本体、高光。
 * <p>
 * <b>style 2（平面）</b>：还原 1.0.9 那版「真粒子」的观感——五帧贴图随机取帧、
 * 0.17 恒定尺寸、绕 Y/X 的立式朝向、每刻 alpha ×0.8 的指数淡出，见
 * {@link #renderVanillaQuads}。跟随主体与让位机制保留。
 */
public class ShieldParticleRenderer {

    /**
     * 平面形象（style 2）用的贴图：1.0.9「真粒子」版那五帧六边形精灵。
     * <p>
     * 这五张是旧版 jar 里的原始文件（边缘高光 + 半透明芯，和后来那套「实心冷白」不一样）。
     * 旧的 {@code shield_particle_1_*} 仍然被立体形象引用（style 1 的贴图棱柱），不要删。
     */
    static final ResourceLocation[] LEGACY_TEXTURES = {
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_legacy_1_1.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_legacy_1_2.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_legacy_1_3.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_legacy_1_4.png"),
        ResourceLocation.fromNamespaceAndPath("gytrinket", "textures/particle/shield_particle_legacy_1_5.png")
    };

    /** 旧版 quadSize = 0.17（顶点在 ±quadSize 上，所以半边长就是 0.17） */
    private static final float LEGACY_HALF_SIZE = 0.17F;

    /** 旧版每刻 alpha *= 0.8，没有出现动画 */
    private static final float LEGACY_ALPHA_DECAY = 0.8F;

    /** 复用的坐标暂存（渲染线程单线程，按线程各一份，免得每颗粒子都 new 一个数组） */
    static final ThreadLocal<float[]> CENTER = ThreadLocal.withInitial(() -> new float[3]);
    /** 翻滚方向暂存 */
    private static final ThreadLocal<Vector3f> TUMBLE = ThreadLocal.withInitial(Vector3f::new);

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

    public static void render(PoseStack poseStack,
                              net.minecraft.client.renderer.MultiBufferSource bufferSource,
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
                    // 立体宝石：贴图轮廓挤出的六棱柱（历史贴图棱柱渲染器）
                    ShieldParticleTexturedRenderer.renderStyle(poseStack, camera, partialTicks);
            default ->
                    // 三渲二水晶
                    renderVolumetric(poseStack, camera, partialTicks);
        }
    }

    /**
     * 立体两套形象（三渲二水晶 / 立体宝石）的出现 / 消散 / 让位透明度包络。
     * <p>
     * 让位规则：被标记后先等出现动画走完（{@link ShieldParticleRenderManager#APPEAR_TICKS}），
     * 再在 {@link ShieldParticleRenderManager#FADE_TICKS} 刻内压到 0。
     * <p>
     * 平面形象不用这份：它走旧版的指数衰减 {@link #legacyAlpha}。
     * <p>
     * 破裂碎片也不用这份：它有自己的时间轴（顿住 → 炸开 → 坠落消散），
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
     */
    static void tumbleDirection(ShieldParticleData particle, float age,
                                float x, float y, float z, Vector3f out) {
        out.set(x, y, z);
        rotateShard(particle, age, x, y, z, out);
    }

    static Vector3f cellRight(ShieldParticleData particle, float age, Vector3f out) {
        var right = particle.cellRight;
        out.set((float) right.x, (float) right.y, (float) right.z);
        if (particle.isBreak()) {
            rotateShard(particle, age, (float) particle.offsetX, (float) particle.offsetY, (float) particle.offsetZ, out);
        }
        return out;
    }

    private static void rotateShard(ShieldParticleData particle, float age,
                                    float x, float y, float z, Vector3f out) {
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
        Vector3f axis = new Vector3f(x, y, z).cross(hx, hy, hz);
        if (axis.lengthSquared() < 1.0E-6F) {
            return;
        }
        axis.normalize();
        out.rotateAxis(angle, axis.x, axis.y, axis.z);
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

    // ===== 旧版粒子观感（平面四边形，style 2） =====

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
     *   <li><b>朝向</b>：绕 Y 偏航 + 绕 X 俯仰（旧版自定义 {@code FacingCameraMode}），
     *       六边形的竖边始终落在竖直平面里，不像球面基向量那样随方位角自转；</li>
     *   <li><b>透明度</b>：每刻 {@code alpha *= 0.8} 指数衰减，没有淡入；</li>
     *   <li><b>材质</b>：默认随年龄每 2 刻换一帧（1→5 后停在最后一帧）；
     *       开「随机材质」则退化成旧版的整颗随机取帧、寿命内不换帧；</li>
     *   <li><b>单颗</b>：每处只画一颗（旧版的「每处连发两颗」双倍规则已取消）；</li>
     *   <li><b>无辉光层</b>：旧版没有额外加色光晕，亮边全靠贴图自己带。</li>
     * </ul>
     * 跟随主体与让位机制保持不变：位置仍按实体插值算，让位只是额外乘一个淡出系数。
     * <p>
     * 传入的矩阵已经包含「相机旋转 × 平移(-相机位置)」：
     * 非光影路径由 PoseStack 传入，光影路径传入 AFTER_PARTICLES 保存的矩阵。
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
                tumbleDirection(particle, age, nx, ny, nz, TUMBLE.get());
                nx = TUMBLE.get().x;
                ny = TUMBLE.get().y;
                nz = TUMBLE.get().z;
            }

            Vector3f right = cellRight(particle, age, TUMBLE.get());
            // Flat quads use the opposite winding from the inward-facing prism.
            float rightX = -right.x, rightY = -right.y, rightZ = -right.z;
            float upX = right.y * nz - right.z * ny;
            float upY = right.z * nx - right.x * nz;
            float upZ = right.x * ny - right.y * nx;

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

            // 每处只画一颗（旧版的「每处连发两颗」双倍规则已取消）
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
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR);

        // 右下
        buffer.addVertex(matrix,
                        px + halfSize * (rightX - upX),
                        py + halfSize * (rightY - upY),
                        pz + halfSize * (rightZ - upZ))
              .setUv(1.0F, 1.0F).setColor(color);
        // 右上
        buffer.addVertex(matrix,
                        px + halfSize * (rightX + upX),
                        py + halfSize * (rightY + upY),
                        pz + halfSize * (rightZ + upZ))
              .setUv(1.0F, 0.0F).setColor(color);
        // 左上
        buffer.addVertex(matrix,
                        px + halfSize * (-rightX + upX),
                        py + halfSize * (-rightY + upY),
                        pz + halfSize * (-rightZ + upZ))
              .setUv(0.0F, 0.0F).setColor(color);
        // 左下
        buffer.addVertex(matrix,
                        px + halfSize * (-rightX - upX),
                        py + halfSize * (-rightY - upY),
                        pz + halfSize * (-rightZ - upZ))
              .setUv(0.0F, 1.0F).setColor(color);

        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    /**
     * 旧版透明度：每刻 {@code alpha *= 0.8}，没有出现动画。
     * <p>
     * 让位是后来才有的机制（旧版没有），这里作为额外系数叠上去：
     * 被标记后按 {@link ShieldParticleRenderManager#FADE_TICKS} 刻线性压到 0。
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
     */
    public static void renderWithSavedMatrices(PoseStack poseStack,
                                               net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                               Camera camera,
                                               float partialTicks,
                                               Matrix4f savedProjection,
                                               Matrix4f savedModelView,
                                               Matrix4f savedPoseStackMat) {
        if (savedProjection == null || savedModelView == null || savedPoseStackMat == null) return;

        int style = ClientConfig.SHIELD_PARTICLE_STYLE.get();

        // 立体宝石走历史贴图棱柱渲染器：它自己会压入/恢复投影与 model-view，直接委托
        if (style == STYLE_GEM) {
            ShieldParticleTexturedRenderer.renderWithSavedMatrices(poseStack, bufferSource, camera, partialTicks,
                    savedProjection, savedModelView, savedPoseStackMat);
            return;
        }

        Matrix4f irisProjection = new Matrix4f(RenderSystem.getProjectionMatrix());

        RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.identity();
        // 顶点已经用 savedModelView 预先旋转过，ModelViewMat 必须是单位矩阵，
        // 否则会二次旋转（光影下 AFTER_LEVEL 的矩阵状态不可依赖，显式同步一次）
        RenderSystem.applyModelViewMatrix();

        Minecraft mc = Minecraft.getInstance();
        Camera cam = camera != null ? camera : mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = cam.getPosition();

        Matrix4f matrix = new Matrix4f(savedModelView);
        matrix.translate((float) -cameraPos.x, (float) -cameraPos.y, (float) -cameraPos.z);
        if (style == STYLE_FLAT) {
            // 平面粒子：用同一份矩阵直接画四边形，保证和另外两套形象同位置、同动画
            renderVanillaQuads(matrix, partialTicks);
        } else {
            drawParticles(matrix, cam, partialTicks);
        }

        modelViewStack.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(irisProjection, VertexSorting.DISTANCE_TO_ORIGIN);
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

        ShaderInstance shader = ModShaders.getShieldGlassShader();
        if (shader == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Uniform uMode = shader.getUniform("PassMode");
        Uniform uTime = shader.getUniform("GemTime");
        Uniform uViewRot = shader.getUniform("ViewRot");
        if (uViewRot != null) {
            Quaternionf viewRotation = new Quaternionf(camera.rotation()).conjugate(new Quaternionf());
            uViewRot.set(new Matrix4f().rotation(viewRotation));
        }
        if (uTime != null) {
            uTime.set(animationTime(mc, partialTicks));
        }
        // 形象：0 = 三渲二水晶（立体宝石已经走贴图棱柱渲染器，不再共用这套网格）
        Uniform uStyle = shader.getUniform("StyleMode");
        if (uStyle != null) {
            uStyle.set(0.0F);
        }
        // 破裂白热：0 = 常规水晶，1 = 刚碎开的白热瞬间（着色器里化作白光与炸裂纹）
        Uniform uHeat = shader.getUniform("BreakHeat");

        Quaternionf camRotation = new Quaternionf(camera.rotation());
        Vector3f camRight = new Vector3f(1.0F, 0.0F, 0.0F).rotate(camRotation);
        Vector3f camUp = new Vector3f(0.0F, 1.0F, 0.0F).rotate(camRotation);
        Vector3f camForward = new Vector3f(0.0F, 0.0F, -1.0F).rotate(camRotation);
        Vec3 cameraPos = camera.getPosition();

        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(() -> shader);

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
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        if (uMode != null) {
            uMode.set(1.0F);
        }
        drawHaloPass(normalPoses, matrix, camRight, camUp, uHeat, 0.0F);
        if (!breakPoses.isEmpty()) {
            drawHaloPass(breakPoses, matrix, camRight, camUp, uHeat, breakHeat);
        }

        // ---- Pass 2: 晶体本体（半透明，由远到近叠加）----
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        if (uMode != null) {
            uMode.set(0.0F);
        }
        MeshData normalHighlight = drawBodyPass(normalPoses, matrix, uHeat, 0.0F);
        MeshData breakHighlight = drawBodyPass(breakPoses, matrix, uHeat, breakHeat);

        // ---- Pass 3: 加色高光（切面反射 / 倒角棱线 / 虹彩）----
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        if (uMode != null) {
            uMode.set(2.0F);
        }
        drawHighlightPass(normalHighlight, uHeat, 0.0F);
        drawHighlightPass(breakHighlight, uHeat, breakHeat);

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** 光晕 Pass：破裂碎片的加色光晕会随白热一起放大 */
    private static void drawHaloPass(java.util.List<Pose> poses, Matrix4f matrix,
                                     Vector3f camRight, Vector3f camUp,
                                     @Nullable Uniform uHeat, float heat) {
        if (poses.isEmpty()) {
            return;
        }
        if (uHeat != null) {
            uHeat.set(heat);
        }
        BufferBuilder haloBuffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (Pose pose : poses) {
            ShieldShardMesh.buildHalo(haloBuffer, matrix, pose.x, pose.y, pose.z,
                    camRight, camUp, pose.dir,
                    pose.size * (1.0F + 0.30F * pose.heat), pose.alpha,
                    pose.seedA, pose.seedB, pose.heightT);
        }
        BufferUploader.drawWithShader(haloBuffer.buildOrThrow());
    }

    /** 本体和高光共用同一帧的顶点，但仍按原顺序绘制、分别设置混合和白热。 */
    @Nullable
    private static MeshData drawBodyPass(java.util.List<Pose> poses, Matrix4f matrix,
                                         @Nullable Uniform uHeat, float heat) {
        if (poses.isEmpty()) {
            return null;
        }
        if (uHeat != null) {
            uHeat.set(heat);
        }
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (Pose pose : poses) {
            emitShard(buffer, matrix, pose);
        }
        MeshData body = buffer.build();
        if (body == null) return null;
        MeshData highlight = ShieldShardMesh.copyForHighlight(body);
        BufferUploader.drawWithShader(body);
        return highlight;
    }

    private static void drawHighlightPass(@Nullable MeshData highlight, @Nullable Uniform uHeat, float heat) {
        if (highlight == null) return;
        if (uHeat != null) uHeat.set(heat);
        BufferUploader.drawWithShader(highlight);
    }

    /** 三渲二水晶的 14 面网格（立体宝石走 {@link ShieldParticleTexturedRenderer}，不在这里） */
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
            out.size = SHARD_MAX_SIZE * pop;
        }
        out.seedA = particle.seedA;
        out.seedB = particle.seedB;
        out.heat = breakHeat(particle, partialTicks);
        // 三渲二水晶的垂直色带：粒子生成在半径 1 的球面上，offsetY 就是它的"海拔"。
        // 整层壳共享同一条色带（壳顶近白、壳底深蓝），而不是每片各画各的。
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

        // 球面法线（粒子相对球心的方向），与旧版一致；破裂碎片再叠加整体翻滚
        float dx = (float) (particle.offsetX);
        float dy = (float) (particle.offsetY);
        float dz = (float) (particle.offsetZ);
        float r = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        Vector3f dir;
        if (r > 1.0E-4F) {
            dir = new Vector3f(dx / r, dy / r, dz / r);
        } else {
            dir = new Vector3f(0.0F, 1.0F, 0.0F);
        }
        if (breaking) {
            tumbleDirection(particle, age, dir.x, dir.y, dir.z, dir);
        }
        float dirX = dir.x;
        float dirY = dir.y;
        float dirZ = dir.z;
        // 球面排列：法线 = 粒子相对球心的方向
        out.dir.set(dirX, dirY, dirZ);

        cellRight(particle, age, out.right);
        Vector3f up = out.right.cross(dir, new Vector3f());
        out.up.set(up);

        if (breaking) {
            // 碎片翻滚：绕自身法线自旋，right/up 在这个平面内转一个角度。
            // 两套立体网格都拿这组基向量建面，所以转的是同一件事。
            float ang = ShieldBreakAnim.spin(particle, age);
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            out.up.set(up).mul(ca).fma(sa, out.right);
            out.right.mul(ca).fma(-sa, up);
        }
        return true;
    }

    private static float smoothstep(float t) {
        float x = t < 0.0F ? 0.0F : (t > 1.0F ? 1.0F : t);
        return x * x * (3.0F - 2.0F * x);
    }

}
