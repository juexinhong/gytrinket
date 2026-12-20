package com.gytrinket.shared.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;

/** 远处构造体只省略小型非发光细节。炮管、长条支架和发光面仍使用原几何体。 */
public final class ConstructDetail<T extends LivingEntity> extends EntityModel<T> {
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
        float projection = Math.abs(projectionM11(RenderSystem.getProjectionMatrix()));
        int height = Minecraft.getInstance().getWindow().getHeight();
        return useReduced(distanceSquared, entity.getScale() * modelScale, projection, height) ? this : full;
    }

    private static float projectionM11(com.mojang.math.Matrix4f projection) {
        FloatBuffer buffer = FloatBuffer.allocate(16);
        projection.store(buffer);
        return buffer.get(5);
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
