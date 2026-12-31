package com.gytrinket.shared.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;

/** 远处构造体只省略小型非发光细节。炮管、长条支架和发光面仍使用原几何体。 */
public class ConstructDetail<T extends LivingEntity> extends EntityModel<T> {
    // 只统计实际提交的编队构造体。多遍渲染按实体 ID 去重，达到上限后停止写入。
    private static final int CROWD_ENTER = 64;
    private static final int CROWD_EXIT = 48;
    private static final IntOpenHashSet visible = new IntOpenHashSet(CROWD_ENTER);
    private static boolean crowded;
    private static boolean grouped;

    // 使用上帧数量，避免同一帧内因提交顺序不同而改变模型。仅由渲染线程调用。
    public static void beginFrame() {
        crowded = visible.size() >= (crowded ? CROWD_EXIT : CROWD_ENTER);
        grouped = visible.size() >= (grouped ? 9 : 12);
        visible.clear();
    }

    private final EntityModel<T> full;
    private final ModelPartSubset reduced;

    public ConstructDetail(EntityModel<T> full, ModelPart root, @Nullable EmissiveModel glow) {
        super(full::renderType);
        this.full = full;
        reduced = reduce(root, glow);
    }

    static ModelPartSubset reduce(ModelPart root, @Nullable EmissiveModel glow) {
        return ModelPartSubset.select(root, (cube, pose) -> {
            if (glow != null && glow.includes(cube)) return true;
            float x = cube.maxX - cube.minX;
            float y = cube.maxY - cube.minY;
            float z = cube.maxZ - cube.minZ;
            return Math.max(x, Math.max(y, z)) > 5 || Math.max(x * y, Math.max(x * z, y * z)) > 6;
        });
    }

    public EntityModel<T> select(T entity, double distanceSquared) {
        return select(entity, distanceSquared, 1.0F);
    }

    public EntityModel<T> select(T entity, double distanceSquared, float modelScale) {
        return select(entity, distanceSquared, modelScale, false);
    }

    public static boolean isGrouped() {
        return grouped;
    }

    public static boolean isCrowded() {
        return crowded;
    }

    public EntityModel<T> selectFormation(T entity, double distanceSquared, float modelScale) {
        if (visible.size() < CROWD_ENTER) visible.add(entity.getId());
        return select(entity, distanceSquared, modelScale, crowded);
    }

    // 中等规模时只提前切换零件多的炮台，不改变其他构造体的切换距离。
    public EntityModel<T> selectTurret(T entity, double distanceSquared) {
        if (visible.size() < CROWD_ENTER) visible.add(entity.getId());
        if (!grouped || crowded) return select(entity, distanceSquared, 1.0F, crowded);
        float projection = Math.abs(projectionM11(RenderSystem.getProjectionMatrix()));
        int height = Minecraft.getInstance().getWindow().getHeight();
        return useGroupedTurret(distanceSquared, entity.getScale(), projection, height) ? this : full;
    }

    static boolean useGroupedTurret(double distanceSquared, float scale, float projection, int height) {
        double threshold = scale * Math.max(16.0, height * projection / 76.0);
        return distanceSquared > threshold * threshold;
    }

    private EntityModel<T> select(T entity, double distanceSquared, float modelScale, boolean dense) {
        float projection = Math.abs(projectionM11(RenderSystem.getProjectionMatrix()));
        int height = Minecraft.getInstance().getWindow().getHeight();
        float scale = entity.getScale() * modelScale;
        if (dense) {
            // 大编队提前采用已烘焙的远景模型，近景、望远镜和高分辨率仍按投影大小保留细节。
            double threshold = scale * Math.max(6.0, height * projection / 180.0);
            return distanceSquared > threshold * threshold ? this : full;
        }
        return useReduced(distanceSquared, scale, projection, height) ? this : full;
    }

    // 仅在渲染线程访问。1.19 的 Matrix4f 未公开 m11。
    private static final FloatBuffer PROJECTION = FloatBuffer.allocate(16);

    private static float projectionM11(com.mojang.math.Matrix4f projection) {
        PROJECTION.clear();
        projection.store(PROJECTION);
        return PROJECTION.get(5);
    }

    public boolean includes(ModelPart.Cube cube) {
        return reduced.includes(cube);
    }

    public ModelPart posedRoot() {
        return reduced.posedRoot();
    }

    // 1080p、垂直视角 70° 时约 36 格。放大实体、高分辨率和望远镜延后切换。
    static boolean useReduced(double distanceSquared, float scale, float projection, int height) {
        double threshold = scale * Math.max(32.0, height * projection / 43.0);
        return distanceSquared > threshold * threshold;
    }

    @Override
    public void setupAnim(T entity, float limbSwing, float amount, float age, float yaw, float pitch) {
        full.setupAnim(entity, limbSwing, amount, age, yaw, pitch);
    }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay,
                               float red, float green, float blue, float alpha) {
        reduced.posedRoot().render(pose, buffer, light, overlay, red, green, blue, alpha);
    }
}
