package com.gytrinket.shared.client;

import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
import com.gytrinket.gytrinket.core.entity.construct.drone.*;
import com.gytrinket.gytrinket.core.entity.construct.turret.*;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanEntityModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Matrix4f;

import java.io.IOException;
import java.util.IdentityHashMap;

public final class EmissiveModelRegression {
    public static void run() {
        if (ConstructDetail.useReduced(30 * 30, 1, 1.43F, 1080)
                || !ConstructDetail.useReduced(45 * 45, 1, 1.43F, 1080)
                || ConstructDetail.useReduced(45 * 45, 1.5F, 1.43F, 1080)
                || ConstructDetail.useReduced(45 * 45, 1, 10, 1080)
                || ConstructDetail.useReduced(45 * 45, 1, 1.43F, 2160)) {
            throw new AssertionError("Turret detail scale or zoom threshold changed");
        }
        var swarm = com.gytrinket.gytrinket.core.entity.construct.swarm.SwarmEntityModel.createBodyLayer().bakeRoot().getChild("bone");
        if (capture(ConstructDetail.reduce(swarm, null).posedRoot()).size() != 6) {
            throw new AssertionError("Distant swarm must keep the core and four wings");
        }
        check("drone", DroneEntityModel.createBodyLayer().bakeRoot().getChild("bone7"));
        check("assaultdrone", AssaultDroneEntityModel.createBodyLayer().bakeRoot().getChild("bone7"));
        check("defense_drone", DefenseDroneEntityModel.createBodyLayer().bakeRoot().getChild("root"));
        check("wingman", WingmanEntityModel.createBodyLayer().bakeRoot().getChild("bone"));
        check("turret", TurretEntityModel.createBodyLayer().bakeRoot().getChild("bone"));
        check("turret_point_defense", TurretPointDefenseEntityModel.createBodyLayer().bakeRoot().getChild("bone"));
        check("turret_war_machine", TurretWarMachineEntityModel.createBodyLayer().bakeRoot().getChild("bone"));
        check("turret_max", TurretMaxEntityModel.createBodyLayer().bakeRoot().getChild("bone"));
    }

    private static void check(String name, ModelPart root) {
        ResourceLocation texture = new ResourceLocation("gytrinket", "textures/entity/" + name + "2.png");
        try (var input = EmissiveModelRegression.class.getResourceAsStream("/assets/gytrinket/" + texture.getPath());
             NativeImage image = NativeImage.read(input)) {
            EmissiveModel glow = EmissiveModel.filter(image, texture, root, 1);
            var far = ConstructDetail.reduce(root, glow);
            if (name.equals("wingman") || name.equals("defense_drone") || name.equals("assaultdrone")) {
                boolean wingman = name.equals("wingman");
                new ConstructAnimRenderer.RecoilModel(root, glow, far::includes, wingman, wingman ? 0.28F : 0.40F);
            }
            // 先烘焙再调整机械关节，校验发光层没有停留在默认姿态。
            root.getAllParts().forEach(part -> { part.z += 0.25F; part.xRot += 0.125F; });
            if (root.hasChild("shell_casing")) root.getChild("shell_casing").visible = false;
            var all = capture(root);
            var lit = capture(glow.posedRoot());
            if (lit.isEmpty() || lit.size() >= all.size()) throw new AssertionError("No filtering for " + name);
            all.forEach((cube, pose) -> {
                if (glow.includes(cube) != lit.containsKey(cube) || (lit.containsKey(cube) && !pose.equals(lit.get(cube)))) {
                    throw new AssertionError("Glow joint mismatch for " + name);
                }
            });
            var reduced = capture(far.posedRoot());
            if (reduced.size() >= all.size() || !reduced.keySet().containsAll(lit.keySet())) {
                throw new AssertionError("Incorrect distant geometry for " + name);
            }
            reduced.forEach((cube, pose) -> {
                if (!pose.equals(all.get(cube))) throw new AssertionError("Distant pose mismatch for " + name);
            });
            System.out.println("Distant cubes " + name + " " + all.size() + " -> " + reduced.size());
            System.out.println("Glow cubes " + name + " " + all.size() + " -> " + lit.size());
            image.fillRect(0, 0, image.getWidth(), image.getHeight(), -1);
            var replacement = EmissiveModel.filter(image, texture, root, 1);
            if (capture(replacement.posedRoot()).size() != all.size()) {
                throw new AssertionError("Lost cubes after texture replacement for " + name);
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static IdentityHashMap<ModelPart.Cube, Matrix4f> capture(ModelPart root) {
        var poses = new IdentityHashMap<ModelPart.Cube, Matrix4f>();
        root.visit(new PoseStack(), (pose, path, index, cube) -> {
            if (!path.contains("shell_casing")) poses.put(cube, new Matrix4f(pose.pose()));
        });
        return poses;
    }
}
