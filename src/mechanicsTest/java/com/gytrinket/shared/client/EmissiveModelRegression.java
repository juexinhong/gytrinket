package com.gytrinket.shared.client;

import com.gytrinket.gytrinket.core.entity.construct.client.ConstructAnimRenderer;
import com.gytrinket.gytrinket.core.entity.construct.drone.*;
import com.gytrinket.gytrinket.core.entity.construct.turret.*;
import com.gytrinket.gytrinket.core.entity.construct.wingman.WingmanEntityModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Matrix4f;

import java.io.IOException;
import java.util.IdentityHashMap;

public final class EmissiveModelRegression {
    public static void run() {
        ConstructGeometryRegression.run();
        if (ConstructDetail.useGroupedTurret(15 * 15, 1, 1.43F, 720)
                || !ConstructDetail.useGroupedTurret(22 * 22, 1, 1.43F, 1080)
                || ConstructDetail.useGroupedTurret(22 * 22, 1, 1.43F, 2160)
                || ConstructDetail.useGroupedTurret(22 * 22, 1.5F, 1.43F, 1080)
                || ConstructDetail.useGroupedTurret(22 * 22, 1, 8, 720)) {
            throw new AssertionError("Grouped turret detail must follow projected size");
        }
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

    private static void checkFaceMask(ResourceLocation texture) {
        MeshDefinition mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("box", CubeListBuilder.create().texOffs(0, 0)
                .addBox(0, 0, 0, 8, 8, 8), PartPose.ZERO);
        ModelPart root = LayerDefinition.create(mesh, 32, 16).bakeRoot();
        var cube = capture(root).keySet().iterator().next();
        try (NativeImage image = new NativeImage(32, 16, true)) {
            if (EmissiveModel.filter(image, texture, root, 1).faceMask(cube) != 0)
                throw new AssertionError("Empty texture must skip all faces");
            image.setPixelRGBA(4, 12, -1);
            int left = EmissiveModel.filter(image, texture, root, 1).faceMask(cube);
            image.setPixelRGBA(12, 12, 0x000000FF);
            int both = EmissiveModel.filter(image, texture, root, 1).faceMask(cube);
            if (Integer.bitCount(left) != 1 || Integer.bitCount(both) != 2 || (left & both) != left)
                throw new AssertionError("Glow mask must preserve RGB and face order");
            image.fillRect(0, 0, 32, 16, 0);
            image.setPixelRGBA(31, 12, -1);
            if ((EmissiveModel.filter(image, texture, root, 1).faceMask(cube) & left) == 0)
                throw new AssertionError("Lost texture wrap at the edge of a face");
        }
    }

    private static void check(String name, ModelPart root) {
        ResourceLocation texture = new ResourceLocation("gytrinket", "textures/entity/" + name + "2.png");
        if (name.equals("turret")) checkFaceMask(texture);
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
            if (name.startsWith("turret")) {
                int faces = lit.keySet().stream().mapToInt(c -> Integer.bitCount(glow.faceMask(c) & 63)).sum();
                if (faces == 0 || faces >= lit.size() * 6) throw new AssertionError("No empty face filtering: " + name);
                System.out.println("Glow faces " + name + " " + lit.size() * 6 + " -> " + faces);
            }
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
            if (capture(replacement.posedRoot()).size() != all.size()
                    || all.keySet().stream().anyMatch(c -> replacement.faceMask(c) != -1)) {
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
