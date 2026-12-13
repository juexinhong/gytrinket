package com.gytrinket.gytrinket.client;

import com.gytrinket.gytrinket.blocks.GlaucusSummonBeaconBlockEntity;
import com.gytrinket.gytrinket.blocks.GlaucusSummonBeaconBlockEntity.ClientAnimPhase;
import com.gytrinket.gytrinket.blocks.ModBlockEntities;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.client.effect.VolumetricDepthHelper;
import com.gytrinket.gytrinket.client.shader.ModShaders;
import com.gytrinket.gytrinket.client.world.IslandSky;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Relay_MkIII.bbmodel 的南侧浮鳍和能量片绕中心复制四次。 */
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class GlaucusBeaconRenderer implements BlockEntityRenderer<GlaucusSummonBeaconBlockEntity> {
    private static final int HEIGHT = 36;
    private static final float CORE_TOP = 9.86F;
    // 固定在升起后核心的最低位置内侧，悬浮时不会露出缝隙。
    private static final float BEAM_BASE = (CORE_TOP + 3.4F) / 16;
    private static final int BEAM_SIDES = 16;
    private static final ResourceLocation AURA =
            ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "textures/block/glaucus_relay_aura.png");
    private static final ResourceLocation GLOW_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "textures/block/glaucus_relay_glow.png");
    private static final int CHARGE = GlaucusSummonBeaconBlockEntity.SUMMON_CHARGE_TICKS;
    private static final int RETRACT = GlaucusSummonBeaconBlockEntity.RETRACT_TICKS;
    private static final Map<BlockPos, Float> PENDING_BEAMS = new LinkedHashMap<>();
    private static Matrix4f savedProjectionMatrix = null;
    private static Matrix4f savedModelViewMatrix = null;
    private static Vec3 savedCameraPos = null;
    private static float savedCameraYaw = 0.0F;
    private static float savedFogStart = 64.0F;
    private static float savedFogEnd = 256.0F;
    private final RandomSource random = RandomSource.create();
    private final Map<Part, CachedQuads> glowQuadCache = new EnumMap<>(Part.class);

    private record CachedQuads(BakedModel source, List<BakedQuad> quads) {}

    private enum Part {
        BASE("base"), FIN("fin"), CORE("core"), LOCK("lock");

        final ModelResourceLocation model;
        final ModelResourceLocation glow;

        Part(String name) {
            var path = ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "block/relay/" + name);
            model = ModelResourceLocation.standalone(path);
            glow = ModelResourceLocation.standalone(path.withSuffix("_glow"));
        }
    }

    public GlaucusBeaconRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (Part part : Part.values()) {
            event.register(part.model);
            event.register(part.glow);
        }
    }

    @SubscribeEvent
    public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.GLAUCUS_SUMMON_BEACON.get(), GlaucusBeaconRenderer::new);
    }

    // Blockbench 5 关键帧（时间单位为秒，默认线性关键帧自带 ±0.1s 句柄以便与相邻贝塞尔段一致）。
    private record ChannelKey(float t, float v, boolean bezier, float lt, float lv, float rt, float rv) {
        static ChannelKey linear(float t, float v) {
            return new ChannelKey(t, v, false, -0.1F, 0.0F, 0.1F, 0.0F);
        }

        static ChannelKey bezier(float t, float v, float lt, float lv, float rt, float rv) {
            return new ChannelKey(t, v, true, lt, lv, rt, rv);
        }
    }

    // activate (0 .. 1.75s)
    private static final ChannelKey[] ACT_FIN_OUT = {
        ChannelKey.linear(0.00F, 0.00F), ChannelKey.linear(0.15F, 0.00F),
        ChannelKey.linear(0.25F, 1.20F), ChannelKey.linear(0.40F, 0.37F),
        ChannelKey.linear(0.55F, 0.54F)
    };
    private static final ChannelKey[] ACT_FIN_UP = {
        ChannelKey.linear(0.00F, 0.00F), ChannelKey.linear(0.15F, 2.77F)
    };
    private static final ChannelKey[] ACT_CORE_UP = {
        ChannelKey.linear(0.00F, 0.00F), ChannelKey.linear(0.40F, 0.00F),
        ChannelKey.linear(0.55F, 0.22F), ChannelKey.linear(0.70F, 1.34F),
        ChannelKey.linear(0.85F, 2.88F), ChannelKey.linear(1.00F, 3.78F),
        ChannelKey.linear(1.10F, 3.96F), ChannelKey.linear(1.25F, 3.67F),
        ChannelKey.linear(1.35F, 3.28F), ChannelKey.linear(1.50F, 3.72F),
        ChannelKey.linear(1.75F, 3.64F)
    };
    private static final ChannelKey[] ACT_CORE_DEG = {
        ChannelKey.bezier(0.00F, 0.0F, -0.66F, 0.0F, 0.66F, 0.0F),
        ChannelKey.bezier(1.25F, 1350.0F, -0.96333F, 12.9139F, 0.96333F, -12.9139F)
    };
    private static final ChannelKey[] ACT_LOCK_SCALE = {
        ChannelKey.linear(0.00F, 0.0F), ChannelKey.linear(0.15F, 1.5F),
        ChannelKey.linear(0.20F, 1.2F), ChannelKey.linear(0.30F, 1.4F),
        ChannelKey.linear(0.45F, 1.3F)
    };

    // retract (0 .. 1.75s)
    private static final ChannelKey[] RET_FIN_OUT = {
        ChannelKey.bezier(0.00F, 0.54F, -0.75333F, -0.09139F, 0.75333F, 0.09139F),
        ChannelKey.linear(1.55F, 0.00F)
    };
    private static final ChannelKey[] RET_FIN_UP = {
        ChannelKey.bezier(0.00F, 2.77F, -0.75F, 0.14078F, 0.75F, -0.14078F),
        ChannelKey.linear(1.55F, 0.00F)
    };
    private static final ChannelKey[] RET_FIN_DEG = {
        ChannelKey.linear(0.00F, 0.0F),
        ChannelKey.bezier(1.05F, 7.5F, -0.28667F, 0.05183F, 0.28667F, -0.05183F),
        ChannelKey.linear(1.45F, 0.0F)
    };
    private static final ChannelKey[] RET_CORE_UP = {
        ChannelKey.bezier(0.00F, 3.64F, -0.15F, -1.28233F, 0.15F, 1.28233F),
        ChannelKey.linear(0.40F, 3.28F),
        ChannelKey.bezier(0.65F, 3.96F, -0.18F, -0.10768F, 0.18F, 0.10768F),
        ChannelKey.linear(1.35F, 0.00F)
    };
    private static final ChannelKey[] RET_CORE_DEG = {
        ChannelKey.bezier(0.00F, 90.0F, -0.25F, 8.37663F, 0.25F, -8.37663F),
        ChannelKey.bezier(0.65F, 93.0F, -0.29333F, 2.40913F, 0.29333F, -2.40913F),
        ChannelKey.linear(1.35F, 0.0F)
    };
    private static final ChannelKey[] RET_LOCK_SCALE = {
        ChannelKey.bezier(0.00F, 1.3F, -0.17333F, -0.88091F, 0.17333F, 0.88091F),
        ChannelKey.linear(0.35F, 0.0F)
    };

    private static float cubic(float p0, float p1, float p2, float p3, float u) {
        float mu = 1.0F - u;
        return mu * mu * mu * p0 + 3.0F * mu * mu * u * p1 + 3.0F * mu * u * u * p2 + u * u * u * p3;
    }

    private static float sampleTrack(ChannelKey[] keys, float t) {
        if (t <= keys[0].t) return keys[0].v;
        ChannelKey last = keys[keys.length - 1];
        if (t >= last.t) return last.v;
        int i = 1;
        while (i < keys.length - 1 && t > keys[i].t) ++i;
        ChannelKey a = keys[i - 1], b = keys[i];
        float dt = b.t - a.t;
        if (dt <= 1e-6F) return b.v;
        if (!a.bezier && !b.bezier) {
            return Mth.lerp((t - a.t) / dt, a.v, b.v);
        }
        float p0x = a.t, p0y = a.v;
        float p1x = a.t + Mth.clamp(a.rt, 0.0F, dt), p1y = a.v + a.rv;
        float p2x = b.t + Mth.clamp(b.lt, -dt, 0.0F), p2y = b.v + b.lv;
        float p3x = b.t, p3y = b.v;
        float lo = 0.0F, hi = 1.0F;
        for (int iter = 0; iter < 16; iter++) {
            float u = 0.5F * (lo + hi);
            if (cubic(p0x, p1x, p2x, p3x, u) < t) {
                lo = u;
            } else {
                hi = u;
            }
        }
        return cubic(p0y, p1y, p2y, p3y, 0.5F * (lo + hi));
    }

    private static float ramp(float t) {
        float x = Mth.clamp(t, 0, 1);
        return x * x * (3 - 2 * x);
    }

    @Override
    public void render(GlaucusSummonBeaconBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (entity.getLevel() == null) return;
        ClientAnimPhase phase = entity.clientAnimPhase();
        float age = entity.clientAnimAge(partialTick);
        float finOut = 0.0F, finUp = 0.0F, finDeg = 0.0F;
        float coreUp = 0.0F, coreDeg = 0.0F;
        float lockOut = 2.49F, lockUp = 3.27F, lockScale = 0.0F;
        float hover = 0.0F;
        float powerTick = 0.0F;
        float actTick = 0.0F;

        if (phase == ClientAnimPhase.ACTIVATING) {
            actTick = Math.min(35.0F, age * 35.0F / CHARGE);
            float sec = actTick / 20.0F;
            hover = Mth.sin(Math.max(0.0F, age - CHARGE) * Mth.TWO_PI / 32.0F);
            finOut = sampleTrack(ACT_FIN_OUT, sec);
            finUp = sampleTrack(ACT_FIN_UP, sec) + 0.13F * hover;
            coreUp = sampleTrack(ACT_CORE_UP, sec) - 0.19F * hover;
            coreDeg = sampleTrack(ACT_CORE_DEG, sec);
            lockOut = 2.49F + 0.042F * hover;
            lockScale = sampleTrack(ACT_LOCK_SCALE, sec);
            powerTick = actTick;
        } else if (phase == ClientAnimPhase.RETRACTING) {
            float retTick = Math.min(35.0F, age * 35.0F / RETRACT);
            float sec = retTick / 20.0F;
            finOut = sampleTrack(RET_FIN_OUT, sec);
            finUp = sampleTrack(RET_FIN_UP, sec);
            finDeg = sampleTrack(RET_FIN_DEG, sec);
            coreUp = sampleTrack(RET_CORE_UP, sec);
            coreDeg = sampleTrack(RET_CORE_DEG, sec);
            lockOut = 2.52F;
            lockScale = sampleTrack(RET_LOCK_SCALE, sec);
            powerTick = Math.max(0.0F, 35.0F - retTick);
        }

        float ignition = ramp((powerTick - 23.0F) / 4.0F);
        float flash = phase == ClientAnimPhase.ACTIVATING
                ? ramp((actTick - 24.0F) / 3.0F) * ramp((34.0F - actTick) / 7.0F)
                : 0.0F;
        float lockFactor = Mth.clamp(lockScale / 1.3F, 0.0F, 1.0F);
        boolean shadowPass = ShaderModCompat.isRenderingShadows();
        // 两层都要即时提交。固定的方块批次延迟绘制时，会盖住同深度的发光层。
        int passCount = (!shadowPass && powerTick > 0.0F) ? 2 : 1;
        for (int pass = 0; pass < passCount; pass++) {
            boolean lit = pass == 1;
            VertexConsumer vc = buffers.getBuffer(lit ? BeaconRenderTypes.GLOW_LAYER
                    : RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS, false));
            draw(Part.BASE, pose, vc, light, overlay, lit, powerTick / 8.0F);
            pose.pushPose();
            pose.translate(.5, coreUp / 16.0F, .5);
            pose.mulPose(Axis.YP.rotationDegrees(coreDeg));
            pose.translate(-.5, 0, -.5);
            draw(Part.CORE, pose, vc, light, overlay, lit, (powerTick - 9.0F) / 13.0F);
            pose.popPose();
            for (int i = 0; i < 4; i++) {
                pose.pushPose();
                pose.translate(.5, 0, .5);
                pose.mulPose(Axis.YP.rotationDegrees(90 * i));
                if (lockScale > 0.001F) {
                    pose.pushPose();
                    pose.translate(0, (5.05F + lockUp) / 16.0F, (4.66F + lockOut) / 16.0F);
                    pose.scale(lockScale, lockScale, lockScale);
                    pose.translate(-.5F, -5.05F / 16.0F, -12.66F / 16.0F);
                    draw(Part.LOCK, pose, vc, light, overlay, lit, lockFactor);
                    pose.popPose();
                }
                pose.translate(0, (10.4F + finUp) / 16.0F, (5.0F + finOut) / 16.0F);
                pose.mulPose(Axis.XP.rotationDegrees(finDeg));
                pose.translate(-.5F, -10.4F / 16.0F, -13.0F / 16.0F);
                draw(Part.FIN, pose, vc, light, overlay, lit, (powerTick - 6.0F) / 11.0F);
                pose.popPose();
            }
        }
        if (shadowPass) {
            return;
        }

        pose.pushPose();
        pose.translate(.5, 0, .5);
        float top = (coreUp + CORE_TOP) / 16.0F;
        VertexConsumer fx = buffers.getBuffer(RenderType.eyes(AURA));
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        float power = ramp((powerTick - 8.0F) / 13.0F);
        float breath = 1 + .08F * hover;
        // 暗蓝待机光、核心的局部散射和沿装甲边缘的反射。
        halo(pose, fx, 0, top + .055F - .1F * power, 0, .25F + power * .29F + flash * .32F,
                rgb(12 * power, 15 + 83 * power, 37 + 77 * power, breath));
        if (powerTick > 0.0F) {
            for (int i = 0; i < 4; i++) {
                float s = Mth.sin(i * Mth.HALF_PI), c = Mth.cos(i * Mth.HALF_PI);
                if (lockScale > 0.001F) {
                    float r = (4.8F + lockOut) / 16.0F;
                    halo(pose, fx, s*r, (5.05F + lockUp)/16.0F, c*r, .253F * lockFactor,
                            rgb(34, 77, 98, lockFactor * (.78F + flash * .6F)));
                }
                float r = (6.88F + finOut + .09F * finDeg) / 16.0F;
                halo(pose, fx, s*r, (14.1F + finUp)/16.0F, c*r, .32F, rgb(6, 44, 57, power));
                halo(pose, fx, s*r, (17.6F + finUp)/16.0F, c*r, .25F, rgb(5, 33, 45, power));
            }
            if (ignition > 0) {
                // 光束推迟到云层渲染之后再按场景深度（含云层深度）绘制，避免 RenderType.eyes 不写深度导致云层始终盖在光束之上。
                PENDING_BEAMS.put(entity.getBlockPos().immutable(), ignition);
                halo(pose, fx, 0, top, 0, .19F + .16F * flash, rgb(125, 198, 218, ignition));
            }
            if (phase == ClientAnimPhase.ACTIVATING && actTick > 26 && actTick < 35) {
                float t = (actTick - 26) / 9;
                float r = .12F + 1.13F * (1 - (1 - t) * (1 - t));
                pose.pushPose();
                pose.translate(0, .63F + t * .21F, 0);
                pose.mulPose(Axis.XP.rotationDegrees(-90));
                quad(fx, pose.last(), -r, r, r, r, 2, rgb(89, 238, 255, (1 - t) * (1 - t)));
                pose.popPose();
            }
            float yaw = camera.getYRot() * Mth.DEG_TO_RAD;
            float particleAge = phase == ClientAnimPhase.RETRACTING ? (CHARGE + age) : age;
            for (int i = 0; i < 16; i++) {
                float phaseP = (particleAge / (28 + i % 5 * 4) + i * .381966F) % 1;
                float angle = i * 2.4F + phaseP * 1.2F;
                float r = .14F + .23F * phaseP + .058F * (i % 4);
                // 光点接近光柱的屏幕投影时淡出，避免看起来像光柱纹理在滚动。
                float lateral = Math.abs(Mth.cos(angle - yaw) * r);
                float scale = Mth.sin(phaseP * Mth.PI) * power * ramp((lateral - .16F) / .10F);
                if (scale < .001F) continue;
                float size = (.006F + .003F * (i % 4)) * scale;
                pose.pushPose();
                pose.translate(Mth.cos(angle)*r, top - .26F + phaseP * (.9F + 1.45F * ignition), Mth.sin(angle)*r);
                pose.mulPose(camera.rotation());
                quad(fx, pose.last(), -size, size, size, size, 3, rgb(84, 232, 255, scale));
                quad(fx, pose.last(), -5*size, 5*size, 5*size, 5*size, 0, rgb(6, 52, 66, scale));
                pose.popPose();
            }
        }
        pose.popPose();
    }

    /** 清理跨世界残留的待绘光束队列与矩阵缓存。 */
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        PENDING_BEAMS.clear();
        savedProjectionMatrix = null;
        savedModelViewMatrix = null;
        savedCameraPos = null;
    }

    /**
     * 在云层渲染之后绘制信标光束，确保光束与云层、地形和方块实体保持正确的前后深度关系：
     * <ul>
     *   <li>原版 Fast/Fancy：{@code AFTER_WEATHER} 时主缓冲深度已同时包含地形与云层，直接硬件深度测试；</li>
     *   <li>原版 Fabulous：{@code AFTER_LEVEL} 时云层已合成到主画面，硬件测主深度 + 着色器测 {@code cloudsTarget} 深度；</li>
     *   <li>Iris 光影：{@code AFTER_PARTICLES} 保存矩阵，{@code AFTER_LEVEL}（或孤岛补画天空后）采样场景深度绘制。</li>
     * </ul>
     */
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (ShaderModCompat.isRenderingShadows()) return;
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PENDING_BEAMS.clear();
            return;
        }
        if (PENDING_BEAMS.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        boolean shaderActive = ShaderModCompat.isShaderPackInUse();
        boolean fabulous = !shaderActive && mc.levelRenderer.getCloudsTarget() != null;

        if (shaderActive) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                captureStageMatrices(event.getCamera());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                if (IslandSky.willPaintAfterLevel()) {
                    return;
                }
                renderDeferredIris(mc);
                PENDING_BEAMS.clear();
            }
        } else if (fabulous) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                savedFogStart = RenderSystem.getShaderFogStart();
                savedFogEnd = RenderSystem.getShaderFogEnd();
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
                VolumetricDepthHelper.getSceneDepth(event, mc.getMainRenderTarget());
            } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                renderDeferredFabulous(mc, event);
                PENDING_BEAMS.clear();
            }
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            Camera camera = event.getCamera();
            renderDeferredVanilla(mc, camera.getPosition(), camera.getYRot(),
                    RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
            PENDING_BEAMS.clear();
        }
    }

    /** 孤岛维度开启光影时，待 IslandSky.onGameRendererTail 补画天空后再补画信标光束。 */
    public static void renderAfterSky() {
        if (PENDING_BEAMS.isEmpty() || ShaderModCompat.isRenderingShadows()) return;
        if (!ShaderModCompat.isShaderPackInUse() || !IslandSky.willPaintAfterLevel()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        renderDeferredIris(mc);
        PENDING_BEAMS.clear();
    }

    private static void captureStageMatrices(Camera camera) {
        savedProjectionMatrix = new Matrix4f(RenderSystem.getProjectionMatrix());
        savedModelViewMatrix = new Matrix4f(RenderSystem.getModelViewStack());
        savedCameraPos = camera.getPosition();
        savedCameraYaw = camera.getYRot();
        savedFogStart = RenderSystem.getShaderFogStart();
        savedFogEnd = RenderSystem.getShaderFogEnd();
    }

    private static void renderDeferredVanilla(Minecraft mc, Vec3 camPos, float camYaw, float fogStart, float fogEnd) {
        ShaderInstance shader = ModShaders.getGlaucusBeaconBeamShader();
        if (shader == null) {
            renderFallbackEyes(mc, camPos, camYaw);
            return;
        }
        MeshData mesh = buildPendingBeamsMesh(camPos, camYaw);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        RenderSystem.setShaderTexture(0, AURA);
        setUniformSafe(shader, "ViewportSize", (float) Math.max(main.width, 1), (float) Math.max(main.height, 1));
        setUniformSafe(shader, "UseSceneDepth", 0.0F);
        setUniformSafe(shader, "UseCloudsDepth", 0.0F);
        setUniformSafe(shader, "BeamFogStart", fogStart);
        setUniformSafe(shader, "BeamFogEnd", fogEnd);

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        try {
            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void renderDeferredFabulous(Minecraft mc, RenderLevelStageEvent event) {
        ShaderInstance shader = ModShaders.getGlaucusBeaconBeamShader();
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        float camYaw = camera.getYRot();
        if (shader == null) {
            renderFallbackEyes(mc, camPos, camYaw);
            return;
        }
        MeshData mesh = buildPendingBeamsMesh(camPos, camYaw);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        RenderTarget cloudsTarget = mc.levelRenderer.getCloudsTarget();
        int cloudsDepthTex = cloudsTarget != null ? cloudsTarget.getDepthTextureId() : -1;
        int sceneDepthTex = VolumetricDepthHelper.getCapturedDepthTexture(main);

        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();

            RenderSystem.setShaderTexture(0, AURA);
            setUniformSafe(shader, "ViewportSize", (float) Math.max(main.width, 1), (float) Math.max(main.height, 1));
            if (sceneDepthTex > 0) {
                shader.setSampler("SceneDepth", sceneDepthTex);
                setUniformSafe(shader, "UseSceneDepth", 1.0F);
                RenderSystem.disableDepthTest();
            } else {
                setUniformSafe(shader, "UseSceneDepth", 0.0F);
                RenderSystem.enableDepthTest();
            }
            if (cloudsDepthTex > 0) {
                shader.setSampler("CloudsDepth", cloudsDepthTex);
                setUniformSafe(shader, "UseCloudsDepth", 1.0F);
            } else {
                setUniformSafe(shader, "UseCloudsDepth", 0.0F);
            }
            setUniformSafe(shader, "BeamFogStart", savedFogStart);
            setUniformSafe(shader, "BeamFogEnd", savedFogEnd);

            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.enableCull();

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(prevProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void renderDeferredIris(Minecraft mc) {
        if (savedProjectionMatrix == null || savedModelViewMatrix == null || savedCameraPos == null) {
            return;
        }
        ShaderInstance shader = ModShaders.getGlaucusBeaconBeamShader();
        if (shader == null) return;

        MeshData mesh = buildPendingBeamsMesh(savedCameraPos, savedCameraYaw);
        if (mesh == null) return;

        RenderTarget main = mc.getMainRenderTarget();
        int irisDepth = ShaderModCompat.getIrisNoHandDepthTexture();
        if (irisDepth <= 0) {
            irisDepth = ShaderModCompat.getIrisDepthTexture();
        }

        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(savedProjectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.identity();
            mvStack.mul(savedModelViewMatrix);
            RenderSystem.applyModelViewMatrix();

            RenderSystem.setShaderTexture(0, AURA);
            setUniformSafe(shader, "ViewportSize", (float) Math.max(main.width, 1), (float) Math.max(main.height, 1));
            setUniformSafe(shader, "UseCloudsDepth", 0.0F);
            setUniformSafe(shader, "BeamFogStart", savedFogStart);
            setUniformSafe(shader, "BeamFogEnd", savedFogEnd);
            if (irisDepth > 0) {
                shader.setSampler("SceneDepth", irisDepth);
                setUniformSafe(shader, "UseSceneDepth", 1.0F);
                RenderSystem.disableDepthTest();
            } else {
                setUniformSafe(shader, "UseSceneDepth", 0.0F);
                RenderSystem.enableDepthTest();
            }

            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.enableCull();

            RenderSystem.setShader(() -> shader);
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(prevProj, VertexSorting.DISTANCE_TO_ORIGIN);
        }
    }

    private static void renderFallbackEyes(Minecraft mc, Vec3 camPos, float camYaw) {
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType eyesType = RenderType.eyes(AURA);
        VertexConsumer fx = buffers.getBuffer(eyesType);
        PoseStack pose = new PoseStack();
        for (Map.Entry<BlockPos, Float> entry : PENDING_BEAMS.entrySet()) {
            BlockPos pos = entry.getKey();
            pose.pushPose();
            pose.translate(pos.getX() + 0.5D - camPos.x, pos.getY() - camPos.y, pos.getZ() + 0.5D - camPos.z);
            beam(pose, fx, camYaw, entry.getValue(), true);
            pose.popPose();
        }
        buffers.endBatch(eyesType);
    }

    private static MeshData buildPendingBeamsMesh(Vec3 camPos, float camYaw) {
        BufferBuilder buffer = Tesselator.getInstance().begin(
                VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        PoseStack pose = new PoseStack();
        for (Map.Entry<BlockPos, Float> entry : PENDING_BEAMS.entrySet()) {
            BlockPos pos = entry.getKey();
            pose.pushPose();
            pose.translate(pos.getX() + 0.5D - camPos.x, pos.getY() - camPos.y, pos.getZ() + 0.5D - camPos.z);
            beam(pose, buffer, camYaw, entry.getValue(), false);
            pose.popPose();
        }
        return buffer.build();
    }

    // 固定的同心光柱。通断只改变亮度，柱体不跟随核心转动、上下浮动或改变宽度。
    private static void beam(PoseStack pose, VertexConsumer fx, float cameraYaw, float intensity, boolean entityFormat) {
        pose.pushPose();
        pose.translate(0, BEAM_BASE, 0);
        column(fx, pose.last(), .020F, rgb(167, 174, 174, intensity), entityFormat);
        column(fx, pose.last(), .044F, rgb(64, 104, 113, intensity), entityFormat);
        column(fx, pose.last(), .078F, rgb(7, 76, 104, intensity), entityFormat);
        // 只有柔光截面朝向镜头，贴图在垂直方向均匀。
        pose.mulPose(Axis.YP.rotationDegrees(180 - cameraYaw));
        beamQuad(fx, pose.last(), 0, HEIGHT, .41F, .41F, 1, rgb(12, 84, 99, intensity), entityFormat);
        pose.popPose();
    }

    private static void column(VertexConsumer fx, PoseStack.Pose pose, float radius, int color, boolean entityFormat) {
        float x = 0, z = radius;
        for (int i = 1; i <= BEAM_SIDES; i++) {
            float angle = Mth.TWO_PI * i / BEAM_SIDES;
            float nextX = Mth.sin(angle) * radius, nextZ = Mth.cos(angle) * radius;
            columnVertex(fx, pose, x, 0, z, color, entityFormat);
            columnVertex(fx, pose, nextX, 0, nextZ, color, entityFormat);
            columnVertex(fx, pose, nextX, HEIGHT, nextZ, color, entityFormat);
            columnVertex(fx, pose, x, HEIGHT, z, color, entityFormat);
            x = nextX;
            z = nextZ;
        }
    }

    private static void columnVertex(VertexConsumer fx, PoseStack.Pose pose, float x, float y, float z,
                                     int color, boolean entityFormat) {
        // 取光效图右下方纯白区域的中心，固定 UV。
        if (entityFormat) {
            fx.addVertex(pose.pose(), x, y, z).setColor(color).setUv(.75F, .75F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(pose, 0, 1, 0);
        } else {
            fx.addVertex(pose.pose(), x, y, z).setUv(.75F, .75F).setColor(color);
        }
    }

    private static void beamQuad(VertexConsumer fx, PoseStack.Pose pose, float y0, float y1,
                                 float bottom, float top, int tile, int color, boolean entityFormat) {
        if (entityFormat) {
            quad(fx, pose, y0, y1, bottom, top, tile, color);
            return;
        }
        float u = (tile % 2) * .5F + .002F, v = (tile / 2) * .5F + .002F;
        fx.addVertex(pose.pose(), -bottom, y0, 0).setUv(u, v + .496F).setColor(color);
        fx.addVertex(pose.pose(), bottom, y0, 0).setUv(u + .496F, v + .496F).setColor(color);
        fx.addVertex(pose.pose(), top, y1, 0).setUv(u + .496F, v).setColor(color);
        fx.addVertex(pose.pose(), -top, y1, 0).setUv(u, v).setColor(color);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0);
    }

    private static void setUniformSafe(ShaderInstance shader, String name, float v0, float v1) {
        if (shader.getUniform(name) != null) shader.getUniform(name).set(v0, v1);
    }

    private static int rgb(float red, float green, float blue, float weight) {
        return 0xFF000000 | (int)(red * weight) << 16 | (int)(green * weight) << 8 | (int)(blue * weight);
    }

    private static void halo(PoseStack pose, VertexConsumer fx, float x, float y, float z, float radius, int color) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
        // 推到发光零件的前缘，避免正对观察者的光晕被自身几何切成半圆。
        pose.translate(0, 0, radius * .48F);
        quad(fx, pose.last(), -radius, radius, radius, radius, 0, color);
        pose.popPose();
    }

    private static void quad(VertexConsumer fx, PoseStack.Pose pose, float y0, float y1,
                             float bottom, float top, int tile, int color) {
        float u = (tile % 2) * .5F + .002F, v = (tile / 2) * .5F + .002F;
        vertex(fx, pose, -bottom, y0, u, v + .496F, color);
        vertex(fx, pose, bottom, y0, u + .496F, v + .496F, color);
        vertex(fx, pose, top, y1, u + .496F, v, color);
        vertex(fx, pose, -top, y1, u, v, color);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float u, float v, int color) {
        vc.addVertex(pose.pose(), x, y, 0).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0, 0, 1);
    }

    private static float glowAlpha(Part part, float y, float phase) {
        float height = switch (part) {
            case BASE -> y * 1.55F;
            case FIN -> (y - .59F) * 1.55F;
            default -> .5F;
        };
        return ramp(phase * 2.4F - Mth.clamp(height, 0, 1) * 1.4F);
    }

    private List<BakedQuad> getGlowQuads(Part part, BakedModel model) {
        CachedQuads cached = glowQuadCache.get(part);
        if (cached != null && cached.source() == model) {
            return cached.quads();
        }
        List<BakedQuad> allQuads = model.getQuads(null, null, random, ModelData.EMPTY, null);
        List<BakedQuad> filtered = filterEmissiveQuads(allQuads);
        glowQuadCache.put(part, new CachedQuads(model, filtered));
        return filtered;
    }

    /** 过滤掉在发光贴图上完全透明的四边形，避免 gbuffers_beaconbeam（AlphaTests.OFF）覆盖非发光装甲面。 */
    private static List<BakedQuad> filterEmissiveQuads(List<BakedQuad> allQuads) {
        try (InputStream input = Minecraft.getInstance().getResourceManager().open(GLOW_TEXTURE);
             NativeImage image = NativeImage.read(input)) {
            int w = image.getWidth();
            int h = image.getHeight();
            if (w <= 0 || h <= 0) {
                return allQuads;
            }
            List<BakedQuad> result = new ArrayList<>();
            for (BakedQuad quad : allQuads) {
                if (quadHasGlowAlpha(quad, image, w, h)) {
                    result.add(quad);
                }
            }
            return List.copyOf(result);
        } catch (IOException | RuntimeException e) {
            gytrinket.LOGGER.warn("Cannot filter beacon glow quads for {}, using full model", GLOW_TEXTURE, e);
            return allQuads;
        }
    }

    private static boolean quadHasGlowAlpha(BakedQuad quad, NativeImage image, int w, int h) {
        TextureAtlasSprite sprite = quad.getSprite();
        float u0 = sprite.getU0(), u1 = sprite.getU1(), du = u1 - u0;
        float v0 = sprite.getV0(), v1 = sprite.getV1(), dv = v1 - v0;
        if (du <= 1e-6F || dv <= 1e-6F) {
            return true;
        }
        int[] data = quad.getVertices();
        float minU = Float.POSITIVE_INFINITY, maxU = Float.NEGATIVE_INFINITY;
        float minV = Float.POSITIVE_INFINITY, maxV = Float.NEGATIVE_INFINITY;
        for (int k = 0; k < data.length; k += 8) {
            float su = (Float.intBitsToFloat(data[k + 4]) - u0) / du;
            float sv = (Float.intBitsToFloat(data[k + 5]) - v0) / dv;
            if (su < minU) minU = su;
            if (su > maxU) maxU = su;
            if (sv < minV) minV = sv;
            if (sv > maxV) maxV = sv;
        }
        if (minU > maxU || minV > maxV) {
            return true;
        }
        int x0 = Mth.clamp((int) Math.floor(minU * w), 0, w - 1);
        int x1 = Mth.clamp(Math.max(x0 + 1, (int) Math.ceil(maxU * w)), 1, w);
        int y0 = Mth.clamp((int) Math.floor(minV * h), 0, h - 1);
        int y1 = Mth.clamp(Math.max(y0 + 1, (int) Math.ceil(maxV * h)), 1, h);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if ((image.getPixelRGBA(x, y) >>> 24) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void draw(Part part, PoseStack poses, VertexConsumer vc, int light, int overlay, boolean lit, float phase) {
        if (lit && phase <= 0) return;
        var model = Minecraft.getInstance().getModelManager().getModel(lit ? part.glow : part.model);
        var pose = poses.last();
        List<BakedQuad> quads = lit ? getGlowQuads(part, model) : model.getQuads(null, null, random, ModelData.EMPTY, null);
        for (var quad : quads) {
            if (!lit) {
                vc.putBulkData(pose, quad, 1, 1, 1, 1, light, overlay);
                continue;
            }
            // NeoForge 烘焙的 BLOCK 顶点。逐顶点推进通电前沿，避免整件模型突然换色。
            int[] data = quad.getVertices();
            float maxAlpha = 0.0F;
            for (int k = 0; k < data.length; k += 8) {
                float alpha = glowAlpha(part, Float.intBitsToFloat(data[k + 1]), phase);
                if (alpha > maxAlpha) {
                    maxAlpha = alpha;
                }
            }
            if (maxAlpha <= 0.001F) {
                continue;
            }
            var dir = quad.getDirection();
            float fallbackNx = dir != null ? dir.getStepX() : 0.0F;
            float fallbackNy = dir != null ? dir.getStepY() : 1.0F;
            float fallbackNz = dir != null ? dir.getStepZ() : 0.0F;
            for (int k = 0; k < data.length; k += 8) {
                float x = Float.intBitsToFloat(data[k]);
                float y = Float.intBitsToFloat(data[k + 1]);
                float z = Float.intBitsToFloat(data[k + 2]);
                float alpha = glowAlpha(part, y, phase);
                int packedNormal = data[k + 7];
                byte bnx = (byte) (packedNormal & 0xFF);
                byte bny = (byte) ((packedNormal >> 8) & 0xFF);
                byte bnz = (byte) ((packedNormal >> 16) & 0xFF);
                float nx = (bnx != 0 || bny != 0 || bnz != 0) ? bnx / 127.0F : fallbackNx;
                float ny = (bnx != 0 || bny != 0 || bnz != 0) ? bny / 127.0F : fallbackNy;
                float nz = (bnx != 0 || bny != 0 || bnz != 0) ? bnz / 127.0F : fallbackNz;
                vc.addVertex(pose.pose(), x, y, z)
                        .setColor(1F, 1F, 1F, alpha)
                        .setUv(Float.intBitsToFloat(data[k + 4]), Float.intBitsToFloat(data[k + 5]))
                        .setLight(LightTexture.FULL_BRIGHT)
                        .setNormal(pose, nx, ny, nz);
            }
        }
    }

    private static final class BeaconRenderTypes extends RenderType {
        // 视图空间微缩（无屏幕像素偏移）+ 斜率多边形偏移：同时覆盖正视角浮点精度差与斜视角 TAA 抖动引起的深度差，
        // 避免 gbuffers_beaconbeam 与 gbuffers_block 在共面网格上 Z-fighting 闪烁。
        private static final LayeringStateShard GLOW_LAYERING = new LayeringStateShard(
                "gytrinket_beacon_glow_layering",
                () -> {
                    Matrix4fStack mv = RenderSystem.getModelViewStack();
                    mv.pushMatrix();
                    mv.scale(0.99975586F, 0.99975586F, 0.99975586F);
                    RenderSystem.applyModelViewMatrix();
                    RenderSystem.polygonOffset(-2.0F, -10.0F);
                    RenderSystem.enablePolygonOffset();
                },
                () -> {
                    RenderSystem.polygonOffset(0.0F, 0.0F);
                    RenderSystem.disablePolygonOffset();
                    Matrix4fStack mv = RenderSystem.getModelViewStack();
                    mv.popMatrix();
                    RenderSystem.applyModelViewMatrix();
                }
        );

        // 在 Iris 方块实体阶段，只有 RENDERTYPE_BEACON_BEAM_SHADER 会走到自发光管线 gbuffers_beaconbeam
        // （其他实体发光着色器会被重定向到普通 gbuffers_block 而失去光影泛光/自发光效果）。
        static final RenderType GLOW_LAYER = RenderType.create(
                "gytrinket_beacon_glow",
                DefaultVertexFormat.BLOCK,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                false,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_BEACON_BEAM_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(InventoryMenu.BLOCK_ATLAS, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .setLayeringState(GLOW_LAYERING)
                        .createCompositeState(false)
        );

        private BeaconRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                                  boolean affectsCrumbling, boolean sortOnUpload, Runnable setup, Runnable clear) {
            super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setup, clear);
        }
    }


    @Override
    public int getViewDistance() {
        return 192;
    }

    @Override
    public AABB getRenderBoundingBox(GlaucusSummonBeaconBlockEntity entity) {
        double top = entity.clientAnimPhase() != ClientAnimPhase.IDLE ? HEIGHT : .5;
        return new AABB(entity.getBlockPos()).expandTowards(0, top, 0);
    }
}
