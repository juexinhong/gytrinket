package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.core.entity.construct.client.ConstructMesh;
import com.gytrinket.shared.client.ConstructDetail;
import com.gytrinket.shared.client.EmissiveModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** 只用于原版世界渲染。出生、死亡、预览、光影和特殊缓冲仍走原模型。 */
final class TurretMesh extends EntityModel<TurretConstructEntity> {
    // 1.21.1 的 eyes 使用 ONE + ONE 加法混合，仅写颜色。保留原版的 shader、深度测试和状态恢复。
    // 仅普通世界中的烘焙炮台使用，不改变需要从远到近排序的半透明层。
    private static final class AdditiveLights extends RenderType {
        AdditiveLights(RenderType eyes) {
            super("gytrinket_turret_lights", eyes.format(), eyes.mode(), eyes.bufferSize(),
                    false, false, eyes::setupRenderState, eyes::clearRenderState);
        }
    }

    final RenderType lights;
    private final ModelPart[] joints;
    private final ConstructMesh[] pieces;

    private TurretMesh(ConstructDetail<TurretConstructEntity> detail, ModelPart[] joints, ConstructMesh[] pieces, RenderType lights) {
        super(detail::renderType);
        this.joints = joints;
        this.pieces = pieces;
        this.lights = lights;
    }

    static TurretMesh[] bake(ResourceManager resources, ResourceLocation texture, ModelPart root,
                             ConstructDetail<TurretConstructEntity> detail, EmissiveModel emission) {
        if (ShaderModCompat.isShaderModLoaded()) return null;
        ModelPart yaw = root.getChild("turret_yaw");
        ModelPart head = yaw.getChild("turret_head");
        ModelPart[] joints = {root, yaw, head, head.getChild("barrel_left"), head.getChild("barrel_right")};
        var meshes = ConstructMesh.bakeJoints(resources, texture, joints, TurretMesh::fixedChild,
                detail::includes, emission::faceMask);
        if (meshes == null) return null;
        RenderType lights = new AdditiveLights(RenderType.eyes(emission.texture()));
        return new TurretMesh[]{new TurretMesh(detail, joints, meshes[0], lights),
                new TurretMesh(detail, joints, meshes[1], lights)};
    }

    private static boolean fixedChild(String path) {
        if (path.isEmpty()) return true;
        int end = path.indexOf('/', 1);
        String name = path.substring(1, end < 0 ? path.length() : end);
        return switch (name) {
            case "turret_yaw", "turret_head", "barrel_left", "barrel_right", "shell_casing" -> false;
            default -> true;
        };
    }

    @Override
    public void setupAnim(TurretConstructEntity entity, float swing, float amount, float age, float yaw, float pitch) {
        // TurretRenderer 已按实体更新炮塔、俯仰与双炮管的姿态。
    }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
        draw(pose, out, false, light, overlay, color);
    }

    void draw(PoseStack pose, VertexConsumer out, boolean glow, int light, int overlay, int color) {
        pose.pushPose();
        for (int i = 0; i < joints.length; i++) {
            // 根 → 转台 → 俯仰是连续父子；左右炮管分别继承同一个俯仰关节。
            if (i >= 3) pose.pushPose();
            joints[i].translateAndRotate(pose);
            pieces[i].render(pose.last(), out, 0, glow, light, overlay, color);
            if (i >= 3) pose.popPose();
        }
        pose.popPose();
    }
}
